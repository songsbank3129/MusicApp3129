package com.songsbank.muzi;
import android.app.*;
import android.content.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Insets;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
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
 final ArrayList<String> displayedNames=new ArrayList<>();
 final ArrayList<String> filteredNames=new ArrayList<>();
 Map<String,String> lowercaseNames=Collections.emptyMap();
 final Set<String> favorites=new HashSet<>();
 ArrayAdapter<String> adapter;
 PlaybackService service;
 private AppUpdater updater;
 private LaunchIntro intro;
 boolean bound,resumed,onlyLiked,isUserSeeking,libraryReady,filterPending;
 String seekTrack="";
 int loadId;
 final ServiceConnection connection=new ServiceConnection(){
  public void onServiceConnected(ComponentName name,IBinder binder){
   service=((PlaybackService.LocalBinder)binder).getService();
   service.listener=Main.this::refresh;
   refresh();
  }
  public void onServiceDisconnected(ComponentName name){service=null;refresh();}
 };
 final Handler clock=new Handler(Looper.getMainLooper());
 final Handler searchHandler=new Handler(Looper.getMainLooper());
 final Runnable applySearch=this::filter;
 int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 TextView label(LinearLayout row,String s,int size,int color,int weight){
  TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(color);
  v.setGravity(weight==0?17:19);v.setSingleLine();v.setEllipsize(TextUtils.TruncateAt.END);
  v.setPadding(dp(10),0,dp(10),0);v.setMinHeight(dp(48));
  row.addView(v,new LinearLayout.LayoutParams(weight==0?-2:0,-2,weight));return v;
 }
 LinearLayout row(){LinearLayout r=new LinearLayout(this);r.setGravity(17);root.addView(r,-1,-2);return r;}
 void pill(TextView v,int color){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(24));v.setBackground(g);}
 private void applySystemBars(){
  if(Build.VERSION.SDK_INT<Build.VERSION_CODES.R){
   applyLegacyInsets();
   return;
  }
  // Android 15 enforces edge-to-edge for target 35.
  if(Build.VERSION.SDK_INT<35)getWindow().setDecorFitsSystemWindows(false);
  WindowInsetsController controller=getWindow().getInsetsController();
  if(controller!=null)controller.setSystemBarsAppearance(0,
      WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS |
      WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
  root.setOnApplyWindowInsetsListener((v,insets)->{
   Insets bars=insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
   Insets ime=insets.getInsets(WindowInsets.Type.ime());
   v.setPadding(dp(12)+bars.left,dp(8)+bars.top,dp(12)+bars.right,dp(8)+Math.max(bars.bottom,ime.bottom));
   return WindowInsets.CONSUMED;
  });
 }
 @SuppressWarnings("deprecation")
 private void applyLegacyInsets(){
  root.setOnApplyWindowInsetsListener((v,i)->{
   v.setPadding(dp(12)+i.getSystemWindowInsetLeft(),dp(8)+i.getSystemWindowInsetTop(),
                dp(12)+i.getSystemWindowInsetRight(),dp(8)+i.getSystemWindowInsetBottom());
   return i;
  });
 }
 public void onCreate(Bundle saved){
  super.onCreate(saved);
  updater=new AppUpdater(this);
  root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(dark);
  setContentView(root);
  applySystemBars();
  for(Map.Entry<String,?> pref:getPreferences(0).getAll().entrySet()){
   if(pref.getKey().startsWith("like:")&&Boolean.TRUE.equals(pref.getValue()))
    favorites.add(pref.getKey().substring(5));
  }
  LinearLayout top=row();label(top,"♫ Muzi",30,lime,1);
  liked=label(top,"♡ Liked",15,lime,0);pill(liked,0xff262b29);
  liked.setOnClickListener(v->{onlyLiked=!onlyLiked;liked.setText(onlyLiked?"Show all":"♡ Liked");filter();});
  label(top,"⚙",23,grey,0).setOnClickListener(v->settings());
  search=new EditText(this);search.setHint("Search songs");search.setSingleLine();search.setPadding(dp(16),0,dp(16),0);
  pill(search,0xff23262b);root.addView(search,-1,dp(48));
  search.addTextChangedListener(new TextWatcher(){
   public void afterTextChanged(Editable s){
    filterPending=true;
    searchHandler.removeCallbacks(applySearch);
    if(resumed)searchHandler.postDelayed(applySearch,120);
   }
   public void beforeTextChanged(CharSequence s,int a,int b,int c){}
   public void onTextChanged(CharSequence s,int a,int b,int c){}
  });
  status=label(row(),"",14,grey,1);status.setOnClickListener(v->load());
  list=new ListView(this);root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
  adapter=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,displayedNames);
  list.setAdapter(adapter);
  list.setOnItemClickListener((p,v,i,id)->play(shown.get(i)));
  LinearLayout info=row();title=label(info,"Choose a track",18,lime,1);
  heart=label(info,"♡",26,lime,0);
  heart.setOnClickListener(v->{if(current.isEmpty())return;
   boolean like=!favorite(current);
   if(like)favorites.add(current);else favorites.remove(current);
   getPreferences(0).edit().putBoolean("like:"+current,like).apply();
   filter();refresh();
  });
  bar=new SeekBar(this);root.addView(bar,-1,dp(32));
  bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
   public void onProgressChanged(SeekBar s,int n,boolean user){
    if(user&&!isUserSeeking&&service!=null)service.seek(n); // keyboard and accessibility
   }
   public void onStartTrackingTouch(SeekBar s){
    isUserSeeking=true;
    seekTrack=current;
    clock.removeCallbacks(tick);
   }
   public void onStopTrackingTouch(SeekBar s){
    if(!isUserSeeking)return;
    isUserSeeking=false;
    if(service!=null&&seekTrack.equals(service.current))service.seek(s.getProgress());
    scheduleTick();
   }
  });
  LinearLayout buttons=row();
  label(buttons,"Previous",15,-1,0).setOnClickListener(v->step(-1));
  toggle=label(buttons,"Play",17,dark,0);toggle.setMinWidth(dp(92));pill(toggle,lime);
  toggle.setOnClickListener(v->{
   if(service==null)return;
   if(service.hasTrack())service.toggle();else step(1);
  });
  label(buttons,"Next",15,-1,0).setOnClickListener(v->step(1));
  SharedPreferences prefs=getPreferences(0);
  String defaultBase=normalizeBase(DEFAULT_SERVER);
  String savedBase=prefs.getString("base",defaultBase);
  base=normalizeBase(savedBase);
  if(base==null)base="";
  if(prefs.contains("base")&&!base.equals(savedBase))prefs.edit().putString("base",base).apply();
  load();
  if(saved==null && Intent.ACTION_MAIN.equals(getIntent().getAction())){
   intro=new LaunchIntro(this,()->{intro=null;if(resumed)updater.onResume();});
  }
 }

 // Empty selects demo mode. Null signals invalid input to the settings dialog.
 static String normalizeBase(String raw){
  String url=raw==null?"":raw.trim();
  if(url.isEmpty())return "";
  url=url.replaceAll("/+$","");
  if(("DEFAULT_"+"URL").equalsIgnoreCase(url))return "";
  try{
   URI uri=new URI(url).parseServerAuthority();
   if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getHost().isEmpty()
      ||uri.getRawUserInfo()!=null||uri.getRawQuery()!=null||uri.getRawFragment()!=null
      ||uri.getRawAuthority().endsWith(":")||uri.getPort()<-1||uri.getPort()==0||uri.getPort()>65535)return null;
   // Check the decoded path too, including percent-encoded traversal and separators.
   String path=uri.getPath();
   if(path==null||path.indexOf('\\')>=0)return null;
   for(String segment:path.split("/"))if("..".equals(segment))return null;
   for(int i=0;i<path.length();i++){
    char c=path.charAt(i);
    if(Character.isWhitespace(c)||Character.isSpaceChar(c)||Character.isISOControl(c))return null;
   }
   return uri.toASCIIString();
  }catch(URISyntaxException invalid){return null;}
 }
 boolean favorite(String id){return favorites.contains(id);}
 void settings(){
  EditText input=new EditText(this);input.setText(base);input.setHint("https://your-service.run.app");
  AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Music server")
    .setMessage("Leave blank for demo tracks.").setView(input)
    .setPositiveButton("Save",null).setNegativeButton("Cancel",null)
    .setNeutralButton("Check for updates",(d,w)->updater.check(true)).show();
  dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
   String url=normalizeBase(input.getText().toString());
   if(url==null){
    input.setError("Enter an HTTPS URL like https://example.com:8443/muzi without credentials, spaces, .., query or fragment.");
    input.requestFocus();
    return;
   }
   dialog.dismiss();
   if(service!=null&&!url.equals(base))service.stopPlayback();
   getPreferences(0).edit().putString("base",url).apply();
   recreate();
  });
 }
 void filter(){
  searchHandler.removeCallbacks(applySearch);
  filterPending=false;
  if(!libraryReady)return;
  shown.clear();filteredNames.clear();
  String query=search.getText().toString().toLowerCase(Locale.ROOT);
  for(Map.Entry<String,String> track:tracks.entrySet()){
   String id=track.getKey();
   boolean likedTrack=favorite(id);
   if((onlyLiked&&!likedTrack)||!lowercaseNames.get(id).contains(query))continue;
   shown.add(id);
   filteredNames.add((id.equals(current)?"♫   ":"     ")+track.getValue()+(likedTrack?"  ♥":""));
  }
  adapter.setNotifyOnChange(false);
  adapter.clear();
  adapter.addAll(filteredNames);
  adapter.notifyDataSetChanged();
  if(service!=null&&service.hasTrack())service.updateQueue(base,shown,tracks);
  status.setText((base.isEmpty()?"Demo":"Library")+"   •   "+shown.size()+" tracks     ↻ Refresh");
 }
 private static Map<String,String> searchIndex(Map<String,String> library){
  Map<String,String> result=new HashMap<>();
  for(Map.Entry<String,String> item:library.entrySet())
   result.put(item.getKey(),item.getValue().toLowerCase(Locale.ROOT));
  return result;
 }
 void load(){
  if(base.isEmpty()){
   tracks.put("0","Amber Sky");tracks.put("1","Afterglow");
   lowercaseNames=searchIndex(tracks);libraryReady=true;filter();return;
  }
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
    Map<String,String> index=searchIndex(result);
    runOnUiThread(()->{
     if(isDestroyed()||loadId!=request)return;
     tracks=result;lowercaseNames=index;libraryReady=true;filter();
    });
   }catch(Exception e){runOnUiThread(()->{if(!isDestroyed()&&request==loadId)status.setText("Library unavailable • Tap to retry");});}
  }).start();
 }
 void step(int d){if(shown.isEmpty())return;int i=shown.indexOf(current);play(shown.get(i<0?0:(i+d+shown.size())%shown.size()));}
 void play(String id){
  if(service==null||!resumed)return;
  service.updateQueue(base,shown,tracks);
  service.play(id);
  if(service.hasTrack()&&Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED
     &&!getPreferences(0).getBoolean("askedNotifications",false)){
   getPreferences(0).edit().putBoolean("askedNotifications",true).apply();
   requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},1);
  }
 }
 private boolean shouldPoll(){
  return resumed&&!isUserSeeking&&service!=null&&service.playing();
 }
 final Runnable tick=new Runnable(){
  public void run(){
   if(!shouldPoll())return;
   bar.setProgress(service.position());
   scheduleTick();
  }
 };
 private void scheduleTick(){
  clock.removeCallbacks(tick);
  if(shouldPoll())clock.postDelayed(tick,350);
 }
 void refresh(){
  if(!resumed)return;
  String id=service==null?"":service.current;
  if(!current.equals(id)){
   // A track change may disable the slider before Android sends touch-up.
   isUserSeeking=false;
   current=id;
   filter();
  }
  boolean ready=service!=null&&service.ready;
  toggle.setEnabled(service!=null);
  toggle.setText(service!=null&&service.wantsPlayback()?"Pause":"Play");
  title.setText(service==null?"Connecting…":service.title);
  heart.setText(favorite(current)?"♥":"♡");
  bar.setEnabled(ready);
  if(!isUserSeeking){
   bar.setMax(ready?service.duration():0);
   bar.setProgress(ready?service.position():0);
  }
  scheduleTick();
 }
 protected void onStart(){
  super.onStart();
  bound=bindService(new Intent(this,PlaybackService.class),connection,BIND_AUTO_CREATE);
 }
 protected void onResume(){
  super.onResume();resumed=true;
  if(filterPending)filter();
  refresh();if(intro==null)updater.onResume();
 }
 protected void onActivityResult(int request,int result,Intent data){
  super.onActivityResult(request,result,data);
  if(request==AppUpdater.INSTALL_PERMISSION)updater.permissionReturned();
 }
 private void cancelUiWork(){
  resumed=false;isUserSeeking=false;
  clock.removeCallbacksAndMessages(null);
  searchHandler.removeCallbacksAndMessages(null);
 }
 protected void onDestroy(){
  cancelUiWork();loadId++;
  updater.destroy();super.onDestroy();
 }
 protected void onPause(){
  cancelUiWork();if(intro!=null)intro.finish();updater.onPause();super.onPause();
 }
 protected void onStop(){
  if(service!=null)service.listener=null;
  if(bound)unbindService(connection);
  service=null;bound=false;super.onStop();
 }
}
