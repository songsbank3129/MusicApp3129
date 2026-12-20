package com.songsbank.muzi;
import android.app.*;
import android.content.res.AssetFileDescriptor;
import android.graphics.drawable.GradientDrawable;
import android.media.*;
import android.os.*;

import android.widget.*;
import android.text.*;
import java.io.*;
import java.net.*;
import java.util.*;
import org.json.*;

public class Main extends Activity {
 final int lime=0xffcbff68, dark=0xff101215, grey=0xffaab1b7;
 LinearLayout root;
 TextView status,title,toggle,liked;
 EditText search;
 ListView list;
 SeekBar bar;
 String base="",current="",access="";
 LinkedHashMap<String,String> tracks=new LinkedHashMap<>();
 ArrayList<String> shown=new ArrayList<>();
 MediaPlayer player;
 boolean ready,onlyLiked;
 Handler clock=new Handler(Looper.getMainLooper());
 int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 TextView label(LinearLayout row,String s,int size,int color,int weight){
  TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(color);
  v.setGravity(weight==0?17:19);v.setSingleLine();v.setEllipsize(TextUtils.TruncateAt.END);
  v.setPadding(dp(10),0,dp(10),0);v.setMinHeight(dp(48));
  row.addView(v,new LinearLayout.LayoutParams(weight==0?-2:0,-2,weight));return v;
 }
 LinearLayout row(){LinearLayout r=new LinearLayout(this);r.setGravity(17);root.addView(r,-1,-2);return r;}
 void pill(TextView v,int color){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(24));v.setBackground(g);}
 public void onCreate(Bundle saved){
  super.onCreate(saved);
  root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(dark);
  if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
  root.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(dp(12)+i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop()+dp(8),dp(12)+i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom()+dp(8));return i;});
  setContentView(root);
  LinearLayout top=row();label(top,"♫ Muzi",30,lime,1);
  liked=label(top,"♡ Liked",15,lime,0);pill(liked,0xff262b29);
  liked.setOnClickListener(v->{onlyLiked=!onlyLiked;liked.setText(onlyLiked?"Show all":"♡ Liked");filter();});
  
  search=new EditText(this);search.setHint("Search albums and songs");search.setSingleLine();search.setPadding(dp(16),0,dp(16),0);
  pill(search,0xff23262b);root.addView(search,-1,dp(48));
  search.addTextChangedListener(new TextWatcher(){
   public void afterTextChanged(Editable s){filter();}
   public void beforeTextChanged(CharSequence s,int a,int b,int c){}
   public void onTextChanged(CharSequence s,int a,int b,int c){}
  });
  home=label(row(),"Albums",21,lime,1);home.setOnClickListener(v->albums());
  status=label(row(),"",14,grey,1);status.setOnClickListener(v->load());
  list=new ListView(this);root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
  list.setOnItemClickListener((p,v,i,id)->select(i));
  LinearLayout info=row();title=label(info,"Choose a track",18,lime,1);
  TextView heart=label(info,"♡",26,lime,0);
  heart.setOnClickListener(v->{if(current.isEmpty())return;
   getPreferences(0).edit().putBoolean("like:"+current,!favorite(current)).apply();filter();});
  bar=new SeekBar(this);root.addView(bar,-1,dp(32));
  bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
   public void onProgressChanged(SeekBar s,int n,boolean user){if(user&&ready)player.seekTo(n);}
   public void onStartTrackingTouch(SeekBar s){}
   public void onStopTrackingTouch(SeekBar s){}
  });
  LinearLayout buttons=row();
  label(buttons,"Previous",15,-1,0).setOnClickListener(v->step(-1));
  toggle=label(buttons,"Play",17,dark,0);toggle.setMinWidth(dp(92));pill(toggle,lime);
  toggle.setOnClickListener(v->{if(!ready){if(player==null)step(1);return;}
   if(player.isPlaying())player.pause();else player.start();});
  label(buttons,"Next",15,-1,0).setOnClickListener(v->step(1));
  clock.post(new Runnable(){public void run(){
   if(ready)bar.setProgress(player.getCurrentPosition());
   toggle.setText(ready?(player.isPlaying()?"Pause":"Play"):player==null?"Play":"Loading");
   heart.setText(favorite(current)?"♥":"♡");clock.postDelayed(this,350);
  }});
  try(BufferedReader in=new BufferedReader(new InputStreamReader(getAssets().open("access.txt")))){access=in.readLine();}catch(Exception e){status.setText("Missing invite");return;}
  load();
  clock.postDelayed(new Runnable(){public void run(){load();clock.postDelayed(this,120000);}},120000);
 }
 boolean favorite(String id){return getPreferences(0).getBoolean("like:"+id,false);}
 String album=null;
 TextView home;
 ArrayList<String> groups=new ArrayList<>(),queue=new ArrayList<>();
 static String group(String path){int i=path.lastIndexOf('/');return i<0?"":path.substring(0,i);}
 static String display(String path){return path.isEmpty()?"Singles":path.replace("/","  /  ");}
 static String song(String path){return path.substring(path.lastIndexOf('/')+1).replaceFirst("[.][^.]+$","");}
 void albums(){album=null;search.setText("");filter();}
 public void onBackPressed(){if(album!=null)albums();else super.onBackPressed();}
 void select(int i){
  if(album==null){
   album=groups.get(i);search.setText("");filter();
   if(!shown.isEmpty())play(shown.get(0));
  }else play(shown.get(i));
 }
 void filter(){
  int pos=list.getFirstVisiblePosition();
  shown.clear();groups.clear();
  ArrayList<String> names=new ArrayList<>();
  TreeMap<String,Integer> counts=new TreeMap<>();
  String q=search.getText().toString().toLowerCase(Locale.ROOT);
  for(String id:tracks.keySet()){
   String path=tracks.get(id),g=group(path);
   if(onlyLiked&&!favorite(id))continue;
   if(!(path+" "+display(g)).toLowerCase(Locale.ROOT).contains(q))continue;
   if(album==null)counts.put(g,counts.getOrDefault(g,0)+1);
   else if(album.equals(g)){shown.add(id);names.add((id.equals(current)?"♫   ":"▷   ")+song(path)+(favorite(id)?"  ♥":""));}
  }
  if(album==null)for(String g:counts.keySet()){
   groups.add(g);names.add("▶    "+display(g)+"   ·   "+counts.get(g));
  }
  home.setText(album==null?"Albums":"‹ Albums    /    "+display(album));
  list.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,names));
  if(pos>0&&pos<names.size())list.setSelection(pos);
  status.setText(names.size()+(album==null?" albums • Tap to play":" songs")+"     ↻ Refresh");
 }
 void load(){
  
  status.setText("Starting Muzi… Allow 1–2 minutes");
  new Thread(()->{
   try{
    HttpURLConnection lookup=(HttpURLConnection)new URL("https://raw.githubusercontent.com/songsbank3129/MusicApp3129/main/muzi-host.txt").openConnection();
    lookup.setConnectTimeout(12000);lookup.setReadTimeout(12000);lookup.setUseCaches(false);
    String endpoint;
    try(BufferedReader in=new BufferedReader(new InputStreamReader(lookup.getInputStream()))){endpoint=in.readLine().trim();}finally{lookup.disconnect();}
    if(!endpoint.matches("https://[a-z0-9-]+[.]onrender[.]com"))throw new IOException();
    HttpURLConnection c=(HttpURLConnection)new URL(endpoint+"/songs").openConnection();
    c.setInstanceFollowRedirects(false);
    c.setRequestProperty("X-Muzi",access);
    
    c.setConnectTimeout(12000);c.setReadTimeout(115000);
    StringBuilder body=new StringBuilder();
    try(BufferedReader reader=new BufferedReader(new InputStreamReader(c.getInputStream(),"UTF-8"))){
     String line;while((line=reader.readLine())!=null)body.append(line);
    }finally{c.disconnect();}
    JSONArray data=new JSONArray(body.toString());LinkedHashMap<String,String> result=new LinkedHashMap<>();
    for(int i=0;i<data.length();i++){JSONObject song=data.getJSONObject(i);String id=song.getString("id");
     if(id.matches("[A-Za-z0-9_-]+"))result.put(id,song.getString("name"));}
    runOnUiThread(()->{base=endpoint;tracks=result;queue.retainAll(tracks.keySet());filter();});
   }catch(Exception e){runOnUiThread(()->status.setText("Server not ready • Tap to retry"));}
  }).start();
 }
 void step(int d){
  if(queue.isEmpty()){if(!groups.isEmpty())select(0);else if(!shown.isEmpty())play(shown.get(0));return;}
  int i=queue.indexOf(current);playQueued(queue.get((i+d+queue.size())%queue.size()));
 }
 void release(){ready=false;if(player!=null)player.release();player=null;}
 void failed(){release();title.setText("Can't play • Choose another song");}
 void play(String id){queue=new ArrayList<>(shown);playQueued(id);}
 void playQueued(String id){
  release();current=id;int pos=list.getFirstVisiblePosition();filter();list.setSelection(pos);title.setText(song(tracks.get(id)));bar.setProgress(0);
  MediaPlayer p=player=new MediaPlayer();
  p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
  p.setOnPreparedListener(m->{if(player==m){ready=true;bar.setMax(m.getDuration());m.start();}});
  p.setOnCompletionListener(m->{if(player==m)step(1);});
  p.setOnErrorListener((m,a,b)->{if(player==m)failed();return true;});
  try{
   HashMap<String,String> headers=new HashMap<>();
   headers.put("X-Muzi",access);
   p.setDataSource(this,android.net.Uri.parse(base+"/stream/"+id),headers);
   p.prepareAsync();
  }catch(Exception e){failed();}
 }
 protected void onDestroy(){clock.removeCallbacksAndMessages(null);release();super.onDestroy();}
}
