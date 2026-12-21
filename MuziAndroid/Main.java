package com.songsbank.muzi;
import android.app.*;
import android.content.*;
import android.graphics.drawable.GradientDrawable;
import android.view.WindowInsets;
import android.os.*;

import android.widget.*;
import android.text.*;
import java.io.*;
import java.net.*;
import java.util.*;
import org.json.*;

public class Main extends Activity {
 private static final String DEFAULT_SERVER="DEFAULT_URL";
 final int lime=0xffcbff68, dark=0xff101215, grey=0xffaab1b7;
 LinearLayout root;
 TextView status,title,toggle,liked,heart;
 EditText search;
 ListView list;
 SeekBar bar;
 String base="",current="";
 LinkedHashMap<String,String> tracks=new LinkedHashMap<>();
 ArrayList<String> shown=new ArrayList<>();
 final ArrayList<String> names=new ArrayList<>();
 ArrayAdapter<String> adapter;
 PlaybackService service;
 private AppUpdater updater;
 boolean bound,resumed,onlyLiked;
 int loadId;
 final ServiceConnection connection=new ServiceConnection(){
  public void onServiceConnected(ComponentName name,IBinder binder){
   service=((PlaybackService.LocalBinder)binder).getService();
   service.listener=Main.this::refresh;
   refresh();
  }
  public void onServiceDisconnected(ComponentName name){service=null;refresh();}
 };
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
 // API 35 enforces edge-to-edge. Older releases use the compatibility paths below.
 @SuppressWarnings("deprecation")
 private void applySystemBars(){
  if(Build.VERSION.SDK_INT>=30&&Build.VERSION.SDK_INT<35)getWindow().setDecorFitsSystemWindows(false);
  root.setOnApplyWindowInsetsListener((v,i)->{
   if(Build.VERSION.SDK_INT>=30){
    android.graphics.Insets bars=i.getInsets(WindowInsets.Type.systemBars());
    v.setPadding(dp(12)+bars.left,dp(8)+bars.top,dp(12)+bars.right,dp(8)+bars.bottom);
   }else{
    v.setPadding(dp(12)+i.getSystemWindowInsetLeft(),dp(8)+i.getSystemWindowInsetTop(),
                 dp(12)+i.getSystemWindowInsetRight(),dp(8)+i.getSystemWindowInsetBottom());
   }
   return i;
  });
 }
 public void onCreate(Bundle saved){
  super.onCreate(saved);
  updater=new AppUpdater(this);
  root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(dark);
  applySystemBars();
  setContentView(root);
  LinearLayout top=row();label(top,"♫ Muzi",30,lime,1);
  liked=label(top,"♡ Liked",15,lime,0);pill(liked,0xff262b29);
  liked.setOnClickListener(v->{onlyLiked=!onlyLiked;liked.setText(onlyLiked?"Show all":"♡ Liked");filter();});
  label(top,"⚙",23,grey,0).setOnClickListener(v->settings());
  search=new EditText(this);search.setHint("Search songs");search.setSingleLine();search.setPadding(dp(16),0,dp(16),0);
  pill(search,0xff23262b);root.addView(search,-1,dp(48));
  search.addTextChangedListener(new TextWatcher(){
   public void afterTextChanged(Editable s){filter();}
   public void beforeTextChanged(CharSequence s,int a,int b,int c){}
   public void onTextChanged(CharSequence s,int a,int b,int c){}
  });
  status=label(row(),"",14,grey,1);status.setOnClickListener(v->load());
  list=new ListView(this);root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
  adapter=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,names);
  list.setAdapter(adapter);
  list.setOnItemClickListener((p,v,i,id)->play(shown.get(i)));
  LinearLayout info=row();title=label(info,"Choose a track",18,lime,1);
  heart=label(info,"♡",26,lime,0);
  heart.setOnClickListener(v->{if(current.isEmpty())return;
   getPreferences(0).edit().putBoolean("like:"+current,!favorite(current)).apply();filter();refresh();});
  bar=new SeekBar(this);root.addView(bar,-1,dp(32));
  bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
   public void onProgressChanged(SeekBar s,int n,boolean user){if(user&&service!=null)service.seek(n);}
   public void onStartTrackingTouch(SeekBar s){}
   public void onStopTrackingTouch(SeekBar s){}
  });
  LinearLayout buttons=row();
  label(buttons,"Previous",15,-1,0).setOnClickListener(v->step(-1));
  toggle=label(buttons,"Play",17,dark,0);toggle.setMinWidth(dp(92));pill(toggle,lime);
  toggle.setOnClickListener(v->{
   if(service==null)return;
   if(service.hasTrack())service.toggle();else step(1);
  });
  label(buttons,"Next",15,-1,0).setOnClickListener(v->step(1));
  String savedBase=getPreferences(0).getString("base",DEFAULT_SERVER);
  base=normalizeBase(savedBase);
  if(base==null)base="";
  load();
 }
 static String normalizeBase(String input){
  String url=input.trim();
  if(url.isEmpty()||url.equals("DEFAULT_URL"))return "";
  try{
   URI uri=new URI(url);
   if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||
      uri.getUserInfo()!=null||uri.getRawQuery()!=null||uri.getRawFragment()!=null||
      uri.getRawAuthority().endsWith(":")||uri.getPort()==0||uri.getPort()>65535)return null;
   return uri.toASCIIString().replaceAll("/+$","");
  }catch(URISyntaxException e){return null;}
 }
 boolean favorite(String id){return getPreferences(0).getBoolean("like:"+id,false);}
 void settings(){
  EditText input=new EditText(this);input.setText(base);input.setHint("https://your-service.run.app");
  new AlertDialog.Builder(this).setTitle("Music server").setMessage("Leave blank for demo tracks.").setView(input)
   .setPositiveButton("Save",(dialog,i)->{
    String url=normalizeBase(input.getText().toString());
    if(url==null){Toast.makeText(this,"Enter a valid HTTPS server URL",0).show();return;}
    if(service!=null&&!url.equals(base))service.stopPlayback();
    getPreferences(0).edit().putString("base",url).apply();recreate();
   }).setNegativeButton("Cancel",null)
   .setNeutralButton("Check for updates",(d,w)->updater.check(true)).show();
 }
 void filter(){
  shown.clear();names.clear();
  String query=search.getText().toString().toLowerCase(Locale.ROOT);
  for(String id:tracks.keySet())if((!onlyLiked||favorite(id))&&tracks.get(id).toLowerCase(Locale.ROOT).contains(query)){
   shown.add(id);names.add((id.equals(current)?"♫   ":"     ")+tracks.get(id)+(favorite(id)?"  ♥":""));
  }
  adapter.notifyDataSetChanged();
  if(service!=null&&service.hasTrack())service.updateQueue(base,shown,tracks);
  status.setText((base.isEmpty()?"Demo":"Library")+"   •   "+shown.size()+" tracks     ↻ Refresh");
 }
 void load(){
  if(base.isEmpty()){tracks.put("0","Amber Sky");tracks.put("1","Afterglow");filter();return;}
  final int request=++loadId;
  status.setText("Loading library…");
  new Thread(()->{
   try{
    HttpURLConnection c=(HttpURLConnection)new URI(base+"/songs").toURL().openConnection();
    c.setConnectTimeout(12000);c.setReadTimeout(30000);
    StringBuilder body=new StringBuilder();
    try(BufferedReader reader=new BufferedReader(new InputStreamReader(c.getInputStream(),"UTF-8"))){
     String line;while((line=reader.readLine())!=null)body.append(line);
    }finally{c.disconnect();}
    JSONArray data=new JSONArray(body.toString());LinkedHashMap<String,String> result=new LinkedHashMap<>();
    for(int i=0;i<data.length();i++){JSONObject song=data.getJSONObject(i);String id=song.getString("id");
     if(id.matches("[A-Za-z0-9_-]+"))result.put(id,song.getString("name"));}
    runOnUiThread(()->{if(isDestroyed()||loadId!=request)return;tracks=result;filter();});
   }catch(Exception e){runOnUiThread(()->{if(!isDestroyed()&&request==loadId)status.setText("Library unavailable • Tap to retry");});}
  }).start();
 }
 void step(int d){if(shown.isEmpty())return;int i=shown.indexOf(current);play(shown.get(i<0?0:(i+d+shown.size())%shown.size()));}
 void play(String id){
  if(service==null||!resumed)return;
  service.updateQueue(base,shown,tracks);
  service.play(id);
  if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED
     &&!getPreferences(0).getBoolean("askedNotifications",false)){
   getPreferences(0).edit().putBoolean("askedNotifications",true).apply();
   requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},1);
  }
 }
 final Runnable tick=new Runnable(){
  public void run(){
   if(!resumed||service==null||!service.playing())return;
   if(!bar.isPressed())bar.setProgress(service.position());
   clock.postDelayed(this,350);
  }
 };
 void refresh(){
  clock.removeCallbacks(tick);
  if(!resumed)return;
  String id=service==null?"":service.current;
  if(!current.equals(id)){current=id;filter();}
  boolean ready=service!=null&&service.ready;
  toggle.setEnabled(service!=null);
  toggle.setText(service!=null&&service.playing()?"Pause":!current.isEmpty()&&!ready?"Loading":"Play");
  title.setText(service==null?"Connecting…":service.title);
  heart.setText(favorite(current)?"♥":"♡");
  bar.setEnabled(ready);
  bar.setMax(ready?service.duration():0);
  if(!bar.isPressed())bar.setProgress(ready?service.position():0);
  if(ready&&service.playing())clock.postDelayed(tick,350);
 }
 protected void onStart(){
  super.onStart();
  bound=bindService(new Intent(this,PlaybackService.class),connection,BIND_AUTO_CREATE);
 }
 protected void onResume(){super.onResume();resumed=true;refresh();updater.onResume();}
 protected void onActivityResult(int request,int result,Intent data){
  super.onActivityResult(request,result,data);
  if(request==AppUpdater.INSTALL_PERMISSION)updater.permissionReturned();
 }
 protected void onDestroy(){updater.destroy();super.onDestroy();}
 protected void onPause(){resumed=false;updater.onPause();clock.removeCallbacks(tick);super.onPause();}
 protected void onStop(){
  if(service!=null)service.listener=null;
  if(bound)unbindService(connection);
  service=null;bound=false;super.onStop();
 }
}
