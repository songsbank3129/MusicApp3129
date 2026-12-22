package com.songsbank.muzi;

import android.app.*;
import android.content.*;
import android.content.res.AssetFileDescriptor;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.*;
import java.io.IOException;
import java.util.*;

// All commands, player callbacks and the in-process binder run on the main thread.
public class PlaybackService extends Service {
 private static final String CHANNEL="playback";
 private static final int NOTE=1;
 private static final String PREV="previous", NEXT="next", PLAY="play", PAUSE="pause", STOP="stop";
 private final AudioAttributes attributes=new AudioAttributes.Builder()
     .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
 private final List<String> queue=new ArrayList<>();
 private Map<String,String> names=Collections.emptyMap();
 private String base="";
 private MediaPlayer player;
 private MediaSession session;
 private AudioManager audio;
 private AudioFocusRequest focus;
 private NotificationManager notifications;
 private boolean started,foreground,receiverRegistered;
 private boolean playWhenReady,resumeOnGain,buffering;
 private int focusGeneration;
 boolean ready;
 String current="",title="Choose a track";
 Runnable listener;

 final class LocalBinder extends Binder {
  PlaybackService getService(){return PlaybackService.this;}
 }
 public IBinder onBind(Intent intent){return new LocalBinder();}
 private final BroadcastReceiver noisy=new BroadcastReceiver(){
  public void onReceive(Context context,Intent intent){
   if(AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction()))pause();
  }
 };
 public void onCreate(){
  super.onCreate();
  audio=getSystemService(AudioManager.class);
  notifications=getSystemService(NotificationManager.class);
  NotificationChannel channel=new NotificationChannel(CHANNEL,"Playback",NotificationManager.IMPORTANCE_LOW);
  channel.setShowBadge(false);
  notifications.createNotificationChannel(channel);
 }

 // A stopped service can remain bound to Main. Acquire these resources only
 // for a playback session and recreate them if the user starts another track.
 private void ensureSession(){
  if(session!=null)return;
  IntentFilter filter=new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
  if(Build.VERSION.SDK_INT>=33)registerReceiver(noisy,filter,Context.RECEIVER_NOT_EXPORTED);
  else registerReceiver(noisy,filter);
  receiverRegistered=true;
  session=new MediaSession(this,"Muzi");
  session.setSessionActivity(openApp());
  session.setCallback(new MediaSession.Callback(){
   public void onPlay(){resume();}
   public void onPause(){pause();}
   public void onSkipToNext(){step(1);}
   public void onSkipToPrevious(){step(-1);}
   public void onSeekTo(long ms){seek((int)Math.min(Integer.MAX_VALUE,Math.max(0,ms)));}
   public void onStop(){stopPlayback();}
  });
 }
 public int onStartCommand(Intent intent,int flags,int startId){
  if(!hasTrack()){stopSelf(startId);return START_NOT_STICKY;}
  String action=intent==null?null:intent.getAction();
  if(PLAY.equals(action))resume();
  else if(PAUSE.equals(action))pause();
  else if(PREV.equals(action))step(-1);
  else if(NEXT.equals(action))step(1);
  else if(STOP.equals(action))stopPlayback();
  return START_NOT_STICKY;
 }
 void updateQueue(String url,List<String> ids,Map<String,String> library){
  boolean controlsChanged=queue.isEmpty()!=ids.isEmpty();
  base=url;
  queue.clear();queue.addAll(ids);
  names=library;
  if(hasTrack()&&controlsChanged)publish();
 }
 private void step(int delta){
  if(queue.isEmpty())return;
  int pos=queue.indexOf(current);
  play(queue.get(pos<0?0:(pos+delta+queue.size())%queue.size()));
 }
 boolean hasTrack(){return player!=null;}
 boolean wantsPlayback(){return playWhenReady;}
 boolean playing(){return ready&&playWhenReady&&!buffering&&player.isPlaying();}
 int position(){return ready?Math.max(0,player.getCurrentPosition()):0;}
 int duration(){return ready?Math.max(0,player.getDuration()):0;}
 void toggle(){
  if(playWhenReady)pause();else resume();
 }
 void seek(int ms){
  if(ready)player.seekTo(Math.max(0,Math.min(duration(),ms)));
 }
 private void abandonFocus(){
  focusGeneration++;
  if(focus!=null)audio.abandonAudioFocusRequest(focus);
  focus=null;
  resumeOnGain=false;
 }
 private boolean requestFocus(){
  if(focus!=null)return true; // transient interruption has just ended
  final int generation=++focusGeneration;
  focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
      .setAudioAttributes(attributes).setWillPauseWhenDucked(true)
      .setOnAudioFocusChangeListener(change->{
       if(generation!=focusGeneration||!hasTrack())return;
       switch(change){
        case AudioManager.AUDIOFOCUS_GAIN:
         if(resumeOnGain)resume();
         break;
        case AudioManager.AUDIOFOCUS_LOSS:
         pause();
         break;
        case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
        case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
         if(playWhenReady)pauseForInterruption(true);
         break;
       }
      }).build();
  if(audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED)return true;
  abandonFocus();
  return false;
 }
 private void resume(){
  if(!hasTrack()||playing())return;
  resumeOnGain=false;
  playWhenReady=true;
  // Android 15 requires a visible app or a foreground service before focus.
  if(!foreground&&!publish())return;
  if(!ready)return;
  try{
   if(requestFocus())player.start();
   else playWhenReady=false;
  }catch(IllegalStateException|SecurityException e){fail();return;}
  publish();
 }
 private void pause(){pauseForInterruption(false);}
 private void pauseForInterruption(boolean transientLoss){
  if(!hasTrack())return;
  // isPlaying() can be false while a started player is rebuffering.
  if(ready&&playWhenReady){
   try{player.pause();}catch(IllegalStateException e){fail();return;}
  }
  playWhenReady=false;
  if(transientLoss)resumeOnGain=true;
  else abandonFocus();
  publish();
 }
 void play(String id){
  if(!names.containsKey(id))return;
  releasePlayer();
  current=id;title=names.get(id);
  playWhenReady=true;
  try{
   ensureSession();
   MediaPlayer p=player=new MediaPlayer();
   if(!started){
    startForegroundService(new Intent(this,PlaybackService.class));
    started=true;
   }
   if(!publish())return;
   p.setWakeMode(this,PowerManager.PARTIAL_WAKE_LOCK);
   p.setAudioAttributes(attributes);
   p.setOnPreparedListener(m->{
    if(m!=player)return;
    ready=true;
    if(playWhenReady)resume();else publish();
   });
   p.setOnInfoListener((m,what,extra)->{
    if(m!=player)return false;
    if(what!=MediaPlayer.MEDIA_INFO_BUFFERING_START&&what!=MediaPlayer.MEDIA_INFO_BUFFERING_END)return false;
    buffering=what==MediaPlayer.MEDIA_INFO_BUFFERING_START;
    publish();
    return true;
   });
   p.setOnSeekCompleteListener(m->{if(m==player)publish();});
   p.setOnCompletionListener(m->{
    if(m!=player)return;
    if(queue.isEmpty())stopPlayback();else step(1);
   });
   p.setOnErrorListener((m,what,extra)->{if(m==player)fail();return true;});
   if(base.isEmpty()){
    try(AssetFileDescriptor file=getAssets().openFd(id+".mp3")){p.setDataSource(file);}
   }else p.setDataSource(base+"/stream/"+id);
   p.prepareAsync();
  }catch(IOException|RuntimeException e){fail();}
 }
 private PendingIntent openApp(){
  Intent open=new Intent(this,Main.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
  return PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_IMMUTABLE);
 }
 private PendingIntent command(String action){
  return PendingIntent.getService(this,0,new Intent(this,PlaybackService.class).setAction(action),
      PendingIntent.FLAG_IMMUTABLE);
 }
 private Notification.Action button(int icon,String label,String action){
  return new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this,icon),
      label,command(action)).build();
 }
 private boolean publish(){
  boolean running=playing(),pausable=playWhenReady;
  int state=running?PlaybackState.STATE_PLAYING:pausable?
      PlaybackState.STATE_BUFFERING:PlaybackState.STATE_PAUSED;
  long actions=PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE|
      PlaybackState.ACTION_STOP;
  if(!queue.isEmpty())actions|=PlaybackState.ACTION_SKIP_TO_PREVIOUS|PlaybackState.ACTION_SKIP_TO_NEXT;
  if(ready)actions|=PlaybackState.ACTION_SEEK_TO;
  session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,title)
      .putString(MediaMetadata.METADATA_KEY_ARTIST,"Muzi").putLong(MediaMetadata.METADATA_KEY_DURATION,duration()).build());
  session.setPlaybackState(new PlaybackState.Builder().setActions(actions)
      .setState(state,position(),running?1f:0f).build());
  session.setActive(true);
  Notification.Builder note=new Notification.Builder(this,CHANNEL)
      .setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(title)
      .setContentText(state==PlaybackState.STATE_BUFFERING?"Loading…":"Muzi")
      .setContentIntent(openApp()).setDeleteIntent(command(STOP))
      .setOnlyAlertOnce(true).setShowWhen(false).setOngoing(pausable)
      .setCategory(Notification.CATEGORY_TRANSPORT).setVisibility(Notification.VISIBILITY_PUBLIC);
  if(!queue.isEmpty())note.addAction(button(android.R.drawable.ic_media_previous,"Previous",PREV));
  note.addAction(pausable?button(android.R.drawable.ic_media_pause,"Pause",PAUSE):
          button(android.R.drawable.ic_media_play,"Play",PLAY));
  if(!queue.isEmpty())note.addAction(button(android.R.drawable.ic_media_next,"Next",NEXT));
  note.addAction(button(android.R.drawable.ic_menu_close_clear_cancel,"Stop",STOP))
      .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken())
          .setShowActionsInCompactView(queue.isEmpty()?new int[]{0}:new int[]{0,1,2}));
  try{
   updateForeground(note.build());
  }catch(IllegalStateException|SecurityException denied){
   // A background restart can be denied after loss of foreground eligibility.
   fail();return false;
  }
  if(listener!=null)listener.run();
  return true;
 }
 private void updateForeground(Notification note){
  if(playWhenReady&&!foreground){
   if(Build.VERSION.SDK_INT>=29)
    startForeground(NOTE,note,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
   else startForeground(NOTE,note);
   foreground=true;
   return;
  }
  if(!playWhenReady&&foreground){
   if(Build.VERSION.SDK_INT>=33)stopForeground(STOP_FOREGROUND_DETACH);
   else stopForeground(false);
   foreground=false;
  }
  // Detached notifications need a fresh, dismissible paused version.
  notifications.notify(NOTE,note);
 }
 private void releasePlayer(){
  ready=playWhenReady=buffering=false;
  MediaPlayer old=player;player=null;
  if(old!=null)old.release();
  abandonFocus();
 }
 private void fail(){finishPlayback("Can't play • Choose another song");}
 void stopPlayback(){finishPlayback("Choose a track");}
 private void clearSession(){
  releasePlayer();
  if(receiverRegistered){unregisterReceiver(noisy);receiverRegistered=false;}
  if(session!=null){
   session.setPlaybackState(new PlaybackState.Builder().setState(PlaybackState.STATE_STOPPED,0,0f).build());
   session.setActive(false);
   session.setCallback(null);
   session.release();
   session=null;
  }
  if(foreground)stopForeground(STOP_FOREGROUND_REMOVE);
  foreground=false;
  notifications.cancel(NOTE); // includes a notification detached on pause
  queue.clear();names=Collections.emptyMap();
  started=false;current="";
 }
 private void finishPlayback(String label){
  clearSession();
  title=label;
  stopSelf();
  if(listener!=null)listener.run();
 }
 public void onDestroy(){
  listener=null;
  clearSession();
  super.onDestroy();
 }
}
