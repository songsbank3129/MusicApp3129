package com.songsbank.muzi;

import android.app.*;
import android.content.*;
import android.content.res.AssetFileDescriptor;
import android.media.*;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.*;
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
 private boolean started,playWhenReady,resumeOnGain;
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
  focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
      .setAudioAttributes(attributes).setWillPauseWhenDucked(true)
      .setOnAudioFocusChangeListener(change->{
       if(change==AudioManager.AUDIOFOCUS_GAIN){
        if(resumeOnGain&&ready){resumeOnGain=false;resume();}
       }else if(change==AudioManager.AUDIOFOCUS_LOSS)pause();
       else if(playing()){
        resumeOnGain=true;player.pause();publish();
       }
      }).build();
  IntentFilter filter=new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
  if(Build.VERSION.SDK_INT>=33)registerReceiver(noisy,filter,RECEIVER_NOT_EXPORTED);
  else registerReceiver(noisy,filter);
  NotificationChannel channel=new NotificationChannel(CHANNEL,"Playback",NotificationManager.IMPORTANCE_LOW);
  channel.setShowBadge(false);
  getSystemService(NotificationManager.class).createNotificationChannel(channel);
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
  base=url;
  if(ids.isEmpty())return;
  queue.clear();queue.addAll(ids);
  // Main replaces the catalogue on refresh. Filtering only changes the ID list.
  names=library;
 }
 private void step(int delta){
  if(queue.isEmpty()){stopPlayback();return;}
  int pos=queue.indexOf(current);
  play(queue.get(pos<0?0:(pos+delta+queue.size())%queue.size()));
 }
 boolean hasTrack(){return player!=null;}
 boolean playing(){return ready&&player.isPlaying();}
 int position(){return ready?Math.max(0,player.getCurrentPosition()):0;}
 int duration(){return ready?Math.max(0,player.getDuration()):0;}
 void toggle(){
  if(playing()||(!ready&&playWhenReady))pause();
  else resume();
 }
 void seek(int ms){
  if(ready)player.seekTo(Math.max(0,Math.min(duration(),ms)));
 }
 private void resume(){
  if(!hasTrack()||playing())return;
  playWhenReady=true;
  if(!ready){publish();return;}
  resumeOnGain=false;
  if(audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED)player.start();
  else playWhenReady=false;
  publish();
 }
 private void pause(){
  if(!hasTrack())return;
  resumeOnGain=playWhenReady=false;
  if(playing())player.pause();
  audio.abandonAudioFocusRequest(focus);
  publish();
 }
 void play(String id){
  if(!names.containsKey(id))return;
  releasePlayer();
  current=id;title=names.get(id);
  playWhenReady=true;
  try{
   MediaPlayer p=new MediaPlayer();
   player=p;
   if(!started){
    startForegroundService(new Intent(this,PlaybackService.class));
    started=true;
   }
   // Promote immediately, before waiting for a network stream or requesting focus.
   publish();
   p.setWakeMode(this,PowerManager.PARTIAL_WAKE_LOCK);
   p.setAudioAttributes(attributes);
   p.setOnPreparedListener(m->{
    if(m!=player)return;
    ready=true;
    if(playWhenReady)resume();else publish();
   });
   p.setOnSeekCompleteListener(m->{if(m==player)publish();});
   p.setOnCompletionListener(m->{if(m==player)step(1);});
   p.setOnErrorListener((m,what,extra)->{if(m==player)fail();return true;});
   if(base.isEmpty()){
    try(AssetFileDescriptor file=getAssets().openFd(id+".mp3")){p.setDataSource(file);}
   }else p.setDataSource(base+"/stream/"+id);
   p.prepareAsync();
  }catch(Exception e){fail();}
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
 private void publish(){
  boolean running=playing(),pausable=running||(!ready&&playWhenReady);
  int state=running?PlaybackState.STATE_PLAYING:!ready&&playWhenReady?
      PlaybackState.STATE_BUFFERING:PlaybackState.STATE_PAUSED;
  long actions=PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE|
      PlaybackState.ACTION_SKIP_TO_PREVIOUS|PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_STOP;
  if(ready)actions|=PlaybackState.ACTION_SEEK_TO;
  session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,title)
      .putString(MediaMetadata.METADATA_KEY_ARTIST,"Muzi").putLong(MediaMetadata.METADATA_KEY_DURATION,duration()).build());
  session.setPlaybackState(new PlaybackState.Builder().setActions(actions)
      .setState(state,position(),running?1f:0f).build());
  session.setActive(true);
  Notification note=new Notification.Builder(this,CHANNEL)
      .setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(title)
      .setContentText(!ready&&playWhenReady?"Loading…":"Muzi")
      .setContentIntent(openApp()).setDeleteIntent(command(STOP))
      .setOnlyAlertOnce(true).setShowWhen(false).setOngoing(pausable)
      .setCategory(Notification.CATEGORY_TRANSPORT).setVisibility(Notification.VISIBILITY_PUBLIC)
      .addAction(button(android.R.drawable.ic_media_previous,"Previous",PREV))
      .addAction(pausable?button(android.R.drawable.ic_media_pause,"Pause",PAUSE):
          button(android.R.drawable.ic_media_play,"Play",PLAY))
      .addAction(button(android.R.drawable.ic_media_next,"Next",NEXT))
      .addAction(button(android.R.drawable.ic_menu_close_clear_cancel,"Stop",STOP))
      .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken())
          .setShowActionsInCompactView(0,1,2)).build();
  startForeground(NOTE,note);
  if(listener!=null)listener.run();
 }
 private void releasePlayer(){
  ready=playWhenReady=resumeOnGain=false;
  MediaPlayer old=player;player=null;
  if(old!=null)old.release();
  audio.abandonAudioFocusRequest(focus);
 }
 private void fail(){finishPlayback("Can't play • Choose another song");}
 void stopPlayback(){finishPlayback("Choose a track");}
 private void finishPlayback(String label){
  releasePlayer();
  started=false;current="";title=label;
  session.setPlaybackState(new PlaybackState.Builder().setState(PlaybackState.STATE_STOPPED,0,0f).build());
  session.setActive(false);
  stopForeground(STOP_FOREGROUND_REMOVE);
  stopSelf();
  if(listener!=null)listener.run();
 }
 public void onDestroy(){
  listener=null;
  releasePlayer();
  unregisterReceiver(noisy);
  session.release();
  super.onDestroy();
 }
}
