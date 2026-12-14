package dev.hotspotcast;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.net.*;
import android.net.wifi.WifiManager;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.exoplayer.*;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.ts.TsExtractor;
import androidx.media3.ui.PlayerView;
import java.util.*;

public final class MainActivity extends Activity {
    static final int INK=0xff091723, PANEL=0xff162c40, MINT=0xff65e3c6, CLOUD=0xffb6c8dc;
    static final int FILES=7, CAPTURE=8, AUDIO=9, NOTIFY=10;
    final Handler handler=new Handler(Looper.getMainLooper());
    LinearLayout body;
    TextView note,detail;
    Button allow,deny;
    boolean audio=true,waiting,hadService;
    int pendingAction;
    Receiver receiver;
    ExoPlayer player;
    PlayerView playerView;
    int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
    GradientDrawable bg(int c){GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(15));return d;}
    int width(){return getResources().getConfiguration().screenWidthDp;}
    void page(String label){
        getWindow().getDecorView().setSystemUiVisibility(0);
        getWindow().setStatusBarColor(INK);getWindow().setNavigationBarColor(INK);
        ScrollView sc=new ScrollView(this);sc.setBackgroundColor(INK);sc.setFillViewport(true);
        body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        int inset=Math.max(dp(20),dp((width()-570)/2));
        body.setPadding(inset,dp(14),inset,dp(20));
        body.setGravity(Gravity.CENTER_VERTICAL);
        sc.addView(body);setContentView(sc);
        text("HOTSPOTCAST    /    "+label,13,MINT,true);
    }
    TextView text(String s,int size,int color,boolean bold){
        TextView v=new TextView(this);v.setText(s);v.setTextColor(color);v.setTextSize(size);
        if(bold)v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(0,dp(5),0,dp(5));body.addView(v);return v;
    }
    Button button(String label,boolean primary,Runnable action){
        Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(17);
        b.setTextColor(primary?INK:Color.WHITE);b.setBackground(bg(primary?MINT:PANEL));
        b.setOnClickListener(v->action.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(52));lp.topMargin=dp(9);
        body.addView(b,lp);return b;
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(CastService.current!=null)sharing();else home(CastService.error);
    }
    void home(String message){
        waiting=false;
        handler.removeCallbacksAndMessages(null);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        page("LOCAL WI-FI");
        text("What would you like to do?",25,Color.WHITE,true);
        text("Connect both devices to one network or your phone’s hotspot. Use video only while parked.",15,CLOUD,false);
        button("Send videos",true,()->choose(FILES));
        text("Play one or more files with the phone locked.",14,CLOUD,false);
        button("Mirror screen",false,()->choose(CAPTURE));
        text("720p live video • keep the sender unlocked.",14,CLOUD,false);
        if(Build.VERSION.SDK_INT>=29){
            CheckBox box=new CheckBox(this);box.setChecked(audio);box.setText("Include supported app audio");
            box.setTextColor(Color.WHITE);box.setOnCheckedChangeListener((b,v)->audio=v);body.addView(box);
        }else audio=false;
        button("Receive",false,this::receive);
        if(!message.isEmpty())text(message,15,0xffffcd90,false);
    }
    void choose(int action){
        pendingAction=action;
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED
            &&!getPreferences(0).getBoolean("asked",false)){
            getPreferences(0).edit().putBoolean("asked",true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIFY);return;
        }
        if(action==FILES){
            Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("video/*").addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true).putExtra(Intent.EXTRA_LOCAL_ONLY,true);
            try{startActivityForResult(pick,FILES);}catch(ActivityNotFoundException e){home("Install a system file picker to select videos.");}
        }else if(audio&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            new AlertDialog.Builder(this).setTitle("Include app audio?")
              .setMessage("Android requires recording permission to capture media playback. HotspotCast does not use your microphone. Some apps block capture.")
              .setPositiveButton("Continue",(d,w)->requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},AUDIO))
              .setNegativeButton("Video only",(d,w)->{audio=false;choose(CAPTURE);}).show();
        }else startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(),CAPTURE);
    }
    @Override public void onRequestPermissionsResult(int request,String[] perms,int[] grants){
        super.onRequestPermissionsResult(request,perms,grants);
        if(request==NOTIFY)choose(pendingAction);
        if(request==AUDIO){
            audio=grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED;
            if(audio)choose(CAPTURE);else home("Audio permission declined. You can still mirror video.");
        }
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK||data==null)return;
        Intent svc=new Intent(this,CastService.class);
        if(request==FILES){
            ClipData c=data.getClipData();
            if(c==null&&data.getData()!=null)c=ClipData.newRawUri("Video",data.getData());
            if(c==null||c.getItemCount()>250){home("Select between 1 and 250 files.");return;}
            svc.setAction("videos").setClipData(c);svc.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }else if(request==CAPTURE){
            svc.setAction("mirror").putExtra("grant",data).putExtra("sound",audio);
        }else return;
        CastService.error="";
        startForegroundService(svc);sharing();
    }
    void sharing(){
        waiting=true;hadService=false;
        page("SENDER");
        note=text("Starting…",23,Color.WHITE,true);
        detail=text("",18,CLOUD,false);
        allow=button("Codes match • start",true,()->answer(true));
        deny=button("Reject",false,()->answer(false));
        button("Stop sharing",false,()->{
            stopService(new Intent(this,CastService.class));home("");
        });
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        check();
    }
    String shown="";
    void answer(boolean ok){
        CastService s=CastService.current;
        if(s!=null && !shown.isEmpty() && shown.equals(s.pending))s.approved=ok?shown:"no";
    }
    void check(){
        if(!waiting)return;
        CastService s=CastService.current;
        if(s==null&&(hadService||!CastService.error.isEmpty())){home(CastService.error);return;}
        shown=s==null?"":s.pending;
        boolean prompt=!shown.isEmpty();
        allow.setVisibility(prompt?View.VISIBLE:View.GONE);
        deny.setVisibility(prompt?View.VISIBLE:View.GONE);
        if(s!=null){
            hadService=true;
            if(s.paired!=null&&!s.live)getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            String title=prompt?shown:s.paired!=null?(s.live?"Live mirror":"Playing on receiver"):s.ip;
            String line=prompt?"Only approve if this code matches your receiver.":s.status;
            if(!note.getText().equals(title))note.setText(title);
            if(!detail.getText().equals(line))detail.setText(line);
        }
        handler.postDelayed(this::check,300);
    }
    String gateway(){
        try{
            WifiManager w=(WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);
            int addr=w.getDhcpInfo().gateway;
            if(addr!=0)return android.text.format.Formatter.formatIpAddress(addr);
        }catch(Exception ignored){}
        return "";
    }
    void receive(){
        page("RECEIVER");
        text("Connect to a phone",26,Color.WHITE,true);
        text("Start sharing on the phone. If needed, replace the address below with the one shown there.",16,CLOUD,false);
        EditText ip=new EditText(this);ip.setTextColor(Color.WHITE);ip.setHint("Phone IP address");ip.setSingleLine();
        ip.setInputType(InputType.TYPE_CLASS_PHONE);ip.setText(gateway());ip.setSelectAllOnFocus(true);body.addView(ip);
        button("Connect",true,()->{
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(ip.getWindowToken(),0);
            connect(ip.getText().toString());
        });
        button("Back",false,()->home(""));
    }
    void connect(String host){
        Receiver r=new Receiver(host);receiver=r;
        page("PAIRING");note=text(r.status,22,Color.WHITE,true);
        button("Cancel",false,()->leave(""));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        handler.post(new Runnable(){public void run(){
            if(receiver==r&&player==null){if(!note.getText().equals(r.status))note.setText(r.status);handler.postDelayed(this,250);}
        }});
        new Thread(()->r.pair(()->runOnUiThread(()->{if(receiver==r)play(r);}),
            ()->runOnUiThread(()->{if(receiver==r)leave(r.count<0?r.status:"Sharing ended.");})),"Pairing").start();
    }
    void play(Receiver r){
        boolean mirror=r.count==0;
        getWindow().getDecorView().setSystemUiVisibility(5894);
        FrameLayout root=new FrameLayout(this);
        playerView=new PlayerView(this);
        root.addView(playerView,new FrameLayout.LayoutParams(-1,-1));
        Button exit=new Button(this);exit.setText("End");exit.setAllCaps(false);exit.setTextColor(Color.WHITE);exit.setBackground(bg(0xb61b3344));
        FrameLayout.LayoutParams pos=new FrameLayout.LayoutParams(dp(72),dp(46),Gravity.TOP|Gravity.END);
        pos.setMargins(0,dp(10),dp(12),0);root.addView(exit,pos);
        exit.setOnClickListener(v->leave(""));
        setContentView(root);
        DefaultLoadControl load=new DefaultLoadControl.Builder()
            .setBufferDurationsMs(mirror?500:8000,mirror?1800:30000,mirror?180:800,mirror?350:1800).build();
        player=new ExoPlayer.Builder(this).setLoadControl(load).build();
        player.setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT,true);
        playerView.setPlayer(player);playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS);
        playerView.setShowSubtitleButton(true);
        playerView.setControllerShowTimeoutMs(2500);
        playerView.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener)exit::setVisibility);
        player.addListener(new Player.Listener(){
            @Override public void onPlayerError(PlaybackException e){
                if(receiver==r)leave("Playback failed • "+e.getErrorCodeName()+". Check the connection or try an H.264/AAC MP4.");
            }
            @Override public void onPlaybackStateChanged(int state){
                if(state==Player.STATE_ENDED&&receiver==r)handler.post(()->{if(receiver==r)leave("Playback finished.");});
            }
        });
        DefaultExtractorsFactory extractor=new DefaultExtractorsFactory();
        if(mirror)extractor.setTsExtractorMode(TsExtractor.MODE_SINGLE_PMT);
        ProgressiveMediaSource.Factory src=new ProgressiveMediaSource.Factory(()->r.new Source(),extractor);
        if(mirror)src.setContinueLoadingCheckIntervalBytes(16384);
        for(int j=0;j<Math.max(1,r.count);j++)
            player.addMediaSource(src.createMediaSource(MediaItem.fromUri("cast://"+(mirror?"mirror":"video")+"/"+j)));
        player.prepare();player.play();
    }
    void disconnect(){
        if(receiver!=null){receiver.close();receiver=null;}
        if(playerView!=null){playerView.setPlayer(null);playerView=null;}
        if(player!=null){player.release();player=null;}
    }
    void leave(String reason){disconnect();home(reason);}
    @Override public void onBackPressed(){
        if(receiver!=null){leave("");return;}
        if(waiting){moveTaskToBack(true);return;}
        super.onBackPressed();
    }
    @Override public void onMultiWindowModeChanged(boolean enabled,android.content.res.Configuration cfg){
        super.onMultiWindowModeChanged(enabled,cfg);
    }
    @Override protected void onStop(){super.onStop();if(player!=null)player.pause();}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);disconnect();super.onDestroy();}
}
