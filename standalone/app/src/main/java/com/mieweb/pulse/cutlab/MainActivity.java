package com.mieweb.pulse.cutlab;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.net.Uri;
import android.os.*;
import android.util.Log;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.common.util.Size;
import androidx.media3.exoplayer.*;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.audio.*;
import androidx.media3.exoplayer.video.VideoFrameMetadataListener;
import androidx.media3.transformer.*;
import java.io.*;
import java.util.*;

public class MainActivity extends Activity implements TextureView.SurfaceTextureListener {
  static final String TAG="CutLab";
  static final int[] targets={3966,3500,3966};
  static final String[] names={"first","cross","return"};
  static final boolean[] flags={false,true,true,false,false,true,true,false};
  static final boolean[] output={false,false,true,true,true,true,false,false};
  boolean trace;
  String group;
  static final int PLAY_MS=2500;
  final Handler main=new Handler(Looper.getMainLooper());
  final List<MediaItem> clips=new ArrayList<>();
  final Deque<long[]> inflight=new ArrayDeque<>();
  final StringBuilder positions=new StringBuilder(), images=new StringBuilder();
  Player p;
  Preview texture;
  Surface surface;
  TextView message;
  int block=-1, trial, generation, target, observed, picture=-1, awaits, frameCount, serial, orderMatches, unknown;
  long origin, play, sought, lastPts=-1;
  boolean recording;
  String id="setup";
  volatile long audioUs=AudioSink.CURRENT_POSITION_NOT_SET;

  class Preview extends TextureView {
    boolean high;
    Preview(Context context) { super(context); }
    void playing(boolean b) { high=b; setRequestedFrameRate(REQUESTED_FRAME_RATE_CATEGORY_DEFAULT); }
    public void setRequestedFrameRate(float rate) { super.setRequestedFrameRate(high?REQUESTED_FRAME_RATE_CATEGORY_HIGH:rate); }
  }
  @Override public void onCreate(Bundle b) {
    super.onCreate(b);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    LinearLayout view=new LinearLayout(this);
    view.setGravity(Gravity.CENTER);
    view.setOrientation(LinearLayout.VERTICAL);
    message=new TextView(this);
    message.setTextSize(17);
    message.setText("Preparing cut playback");
    view.addView(message);
    texture=new Preview(this);
    view.addView(texture,new LinearLayout.LayoutParams(1080,608));
    texture.setSurfaceTextureListener(this);
    try {
      for(int i=0;i<3;i++) {
        File f=new File(getFilesDir(),"beat"+i+".mp4");
        try (InputStream in=getAssets().open((i%2)+".mp4");OutputStream out=new FileOutputStream(f)){in.transferTo(out);}
        MediaItem.Builder item = new MediaItem.Builder().setUri(Uri.fromFile(f));
        if(i!=2) item.setClippingConfiguration(new MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(i==0?500:1000).setEndPositionMs(i==0?4500:2400).build());
        clips.add(item.build());
      }
    } catch (IOException e){throw new RuntimeException(e);}
    trace=getIntent().getBooleanExtra("trace",false);
    setContentView(view);
  }
  void event(String s){Log.i(TAG,"id="+id+" "+s);}
  long ms(){return SystemClock.uptimeMillis();}
  long time(){return ms()-origin;}
  long pos(){return p.getCurrentPosition();}
  @Override public void onSurfaceTextureAvailable(SurfaceTexture st,int w,int h) {
    surface=new Surface(st);event("surface="+w+"x"+h); main.postDelayed(this::nextBlock,500);
  }
  @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st,int w,int h){event("resize="+w+"x"+h);}
  @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st){close();return true;}
  @Override public void onDestroy(){close();super.onDestroy();}
  void close(){
    main.removeCallbacksAndMessages(null);generation++;
    if(p!=null){p.release();p=null;}
    if(surface!=null){surface.release();surface=null;}
  }
  @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {
    int g=generation;
    main.post(()->{
      if(g!=generation || p==null)return;
      frameCount++;
      long ns=st.getTimestamp(), pts=-1;
      for(long[] f:inflight)if(f[1]==ns){pts=f[0];break;}
      if(pts>=0){while(inflight.removeFirst()[1]!=ns){}}
      else if(!inflight.isEmpty()){pts=inflight.removeFirst()[0];orderMatches++;}
      else unknown++;
      if(pts>=0)lastPts=pts;
      if(recording) images.append(time()).append(',').append(pts).append(' ');
    });
  }

  // Observe only reads that Media3 itself performs. Never call the sink from the UI thread.
  AudioSink observe(AudioSink sink,int g){
    sink.setVolume(0f);
    return new ForwardingAudioSink(sink) {
      public void setVolume(float volume){super.setVolume(0f);}
      public long getCurrentPositionUs(boolean ended){
        long result=super.getCurrentPositionUs(ended);
        if(g==generation && result!=AudioSink.CURRENT_POSITION_NOT_SET)audioUs=result;
        return result;
      }
    };
  }
  Composition edit(){
    EditedMediaItemSequence.Builder both=new EditedMediaItemSequence.Builder(Set.of(C.TRACK_TYPE_VIDEO,C.TRACK_TYPE_AUDIO));
    for(MediaItem m:clips) both.addItem(new EditedMediaItem.Builder(m).setDurationUs(6000000).build());
    return new Composition.Builder(List.of(both.build())).build();
  }
  void nextBlock(){
    int g=++generation;
    if(p!=null){p.release();p=null;}
    if(++block>=(trace?flags.length:4)){event("suite=done");message.setText("Finished");return;}
    trial=-1;
    boolean useOutput=trace && output[block];
    String arm=useOutput ? "output" : "baseline";
    if(trace)System.setProperty("pulse.trace.arm",arm);
    group=(trace?arm:"stock")+"-"+(flags[block]?"on":"off")+"-"+block;
    id=group;
    event("block=begin progression="+flags[block]+" version="+MediaLibraryInfo.VERSION);
    message.setText("Preparing "+id);
    audioUs=AudioSink.CURRENT_POSITION_NOT_SET;
    Context context=getApplicationContext();
    LoadControl load=new DefaultLoadControl.Builder().setBufferDurationsMs(500,3000,100,200).build();
    VideoFrameMetadataListener frames=(pts,ns,format,mediaFormat)->{
      main.post(()->{if(g==generation){inflight.addLast(new long[]{pts,ns});if(inflight.size()>16)inflight.removeFirst();}});
    };
    AnalyticsListener stats=new AnalyticsListener(){
      @Override public void onAudioPositionAdvancing(EventTime e,long t){if(g==generation)event("audioAdvance="+(recording?time():-1));}
      @Override public void onAudioUnderrun(EventTime e,int size,long length,long interval){if(g==generation)event("underrun="+(recording?time():-1)+" interval="+interval);}
      @Override public void onAudioSinkError(EventTime e,Exception error){if(g==generation)event("audioError="+error);}
      @Override public void onVideoDecoderInitialized(EventTime e,String name,long t,long dur){if(g==generation)event("decoder="+name);}
    };
    {
      CompositionPlayer c=new CompositionPlayer.Builder(context).setLooper(Looper.getMainLooper()).setLoadControl(load)
        .setPerStreamMediaProgressionEnabled(flags[block])
        .setAudioSink(observe(new DefaultAudioSink.Builder(context).build(),g)).build();
      p=c;c.addAnalyticsListener(stats);
      c.setVideoSurface(surface,new Size(texture.getWidth(),texture.getHeight()));
      c.setComposition(edit(),0); c.setVideoFrameMetadataListener(frames);
    }
    p.addListener(new Player.Listener(){
      @Override public void onPlaybackStateChanged(int state){
        if(g==generation)event("state="+state+" t="+(recording?time():-1)+" pos="+pos()+" buffered="+p.getTotalBufferedDuration());
      }
      @Override public void onPlayerError(PlaybackException error){if(g==generation)event("error="+error.getErrorCodeName());}
    });
    p.prepare();awaits=0;main.postDelayed(this::warm,100);
  }
  void warm(){
    if(p.getPlaybackState()==Player.STATE_READY && lastPts>=0){main.postDelayed(this::next,140);return;}
    if(++awaits>80){event("error=prepare");nextBlock();return;}
    main.postDelayed(this::warm,100);
  }
  void next(){
    if(++trial==targets.length){main.postDelayed(this::nextBlock,150);return;}
    int t=trial;
    target=targets[t];
    id=group+"-"+names[t];
    message.setText(id+"   "+target+" ms");
    inflight.clear();frameCount=0;lastPts=-1;picture=-1;observed=-1;
    sought=ms();
    event("seek="+target);
    p.seekTo(target);
    main.postDelayed(this::settle,35);
  }
  // 16x9 samples pick the centers of the 120px cells drawn into the asset.
  int readPicture(){
    Bitmap b=texture.getBitmap(16,9);
    if(b==null)return -1;
    int bits=0;
    for(int i=0;i<10;i++)if((b.getPixel(i,0)&255)>128)bits|=1<<i;
    b.recycle();
    return (bits&512)==0?-1:bits&511;
  }
  void settle(){
    int expected=target==3500?120:134;
    if(frameCount>0 && p.getPlaybackState()==Player.STATE_READY){
      picture=readPicture();
      if(picture==expected && Math.abs(pos()-target)<=1){
        event("ready="+(ms()-sought)+" expected="+expected+" actual="+picture+" pts="+lastPts+" pos="+pos());
        main.postDelayed(this::start,95);return;
      }
    }
    if(ms()-sought>4500){
      event("invalid=seek pos="+pos()+" expected="+expected+" actual="+picture+" pts="+lastPts+" state="+p.getPlaybackState());
      main.postDelayed(this::next,150);return;
    }
    main.postDelayed(this::settle,35);
  }
  void start(){
    texture.playing(true);
    frameCount=orderMatches=unknown=0;images.setLength(0);positions.setLength(0);
    event("start="+pos()+" base="+lastPts+" audio="+audioUs);
    origin=ms();recording=true;p.play();
    play=0;tick();main.postAtTime(this::end,origin+PLAY_MS);
  }
  void tick(){
    if(!recording)return;
    long now=time();
    positions.append(now).append(',').append(pos()).append(',').append(p.getPlaybackState()).append(',').append(audioUs).append(' ');
    if(positions.length()>2100){event("samples="+positions);positions.setLength(0);}
    do {play++;}while(play*1000/38<=now);
    main.postAtTime(this::tick,origin+play*1000/38);
  }
  void end(){
    recording=false;
    event("samples="+positions);
    event("pictures="+images);
    event("end="+time()+" pos="+pos()+" state="+p.getPlaybackState()+" requested="+p.getPlayWhenReady()+" audio="+audioUs+
          " buffered="+p.getTotalBufferedDuration()+" draws="+frameCount+" byOrder="+orderMatches+" unknown="+unknown+" pts="+lastPts);
    p.pause();texture.playing(false);main.postDelayed(this::next,180);
  }
}
