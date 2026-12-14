package dev.hotspotcast;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.media.projection.*;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;

public final class CastService extends Service {
    static volatile CastService current;
    static volatile String error="";
    static final String STOP="end", CHANNEL="cast";
    final Handler ui=new Handler(Looper.getMainLooper());
    volatile String status="Preparing secure connection…", pending="", approved="";
    volatile boolean running=true, live, sound;
    volatile String ip="";
    final Set<SSLSocket> sockets=ConcurrentHashMap.newKeySet();
    final ExecutorService workers=Executors.newFixedThreadPool(6);
    final List<Uri> items=new ArrayList<>();
    volatile Link tls;
    volatile SSLServerSocket server;
    volatile MediaProjection projection;
    volatile byte[] paired;
    PowerManager.WakeLock wake;
    private boolean started;
    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(i==null||STOP.equals(i.getAction())){ stopSelf();return START_NOT_STICKY; }
        if(started)return START_NOT_STICKY;
        started=true;
        current=this; error="";
        live="mirror".equals(i.getAction());
        sound=i.getBooleanExtra("sound",false);
        try{
            NotificationManager nm=getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Active cast",NotificationManager.IMPORTANCE_LOW));
            PendingIntent end=PendingIntent.getService(this,0,new Intent(this,CastService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE);
            Notification n=new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_cast)
                .setContentTitle(live?"Sharing screen":"Sharing selected videos")
                .setContentText("Tap to open HotspotCast")
                .setContentIntent(PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE))
                .setOngoing(true).addAction(new Notification.Action.Builder(null,"Stop",end).build()).build();
            if(Build.VERSION.SDK_INT>=29)startForeground(1,n,live?ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION:ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            else startForeground(1,n);
            if(live){
                projection=getSystemService(MediaProjectionManager.class).getMediaProjection(Activity.RESULT_OK,i.getParcelableExtra("grant"));
                projection.registerCallback(new MediaProjection.Callback(){
                    @Override public void onStop(){if(running) finishCast("Screen sharing ended. Keep your phone unlocked for live mirroring.");}
                },ui);
            } else{
                ClipData c=i.getClipData();
                for(int j=0;j<c.getItemCount();j++)items.add(c.getItemAt(j).getUri());
            }
            wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"HotspotCast:stream");
            wake.acquire(6*3600_000L);
            ui.postDelayed(()->finishCast("Six-hour session ended."),6*3600_000L);
            ui.postDelayed(()->{if(paired==null)finishCast("Pairing expired. Start a new session.");},180_000L);
            workers.execute(this::listen);
        }catch(Exception e){ finishCast("Could not start sharing. "+message(e)); }
        return START_NOT_STICKY;
    }
    static String message(Throwable e){return e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();}
    void finishCast(String s){if(running){error=s;stopSelf();}}
    void listen(){
        try(SSLServerSocket listener=(tls=new Link()).listen()){
            server=listener;
            ip=Link.addresses();
            status="On the other device, tap Receive and connect to this address.";
            while(running){
                SSLSocket s=(SSLSocket)listener.accept();
                if(sockets.size()>=6 || !running){Link.close(s);continue;}
                sockets.add(s);
                workers.execute(()->serve(s));
            }
        }catch(Exception e){ if(running) finishCast("Could not listen. "+message(e)); }
    }
    void serve(SSLSocket s){
        boolean control=false,mirror=false;
        try(s){
            s.setSoTimeout(8000);
            s.startHandshake();
            byte[] remote=Link.peer(s);
            DataInputStream in=new DataInputStream(s.getInputStream());
            DataOutputStream out=new DataOutputStream(s.getOutputStream());
            if(in.readInt()!=Link.VERSION)return;
            int op=in.readUnsignedByte(),index=in.readInt();
            long start=in.readLong();
            if(op==Link.PAIR){
                String code=Link.code(tls.identity,remote);
                synchronized(this){
                    if(!pending.isEmpty()||paired!=null)return;
                    approved="";pending=code;
                }
                try{
                    for(int n=0;n<450 && running && approved.isEmpty();n++)Thread.sleep(100);
                    if(!running||!approved.equals(code))return;
                    paired=remote;
                    control=true;
                }finally{pending="";approved="";}
                status=live?"Mirroring • leave this phone unlocked":"Sharing "+items.size()+" video(s) • you can lock this phone";
                out.writeInt(live?0:items.size());out.flush();
                s.setSoTimeout(40000);
                while(running && in.read()==1){out.write(1);out.flush();}
                return;
            }
            if(op!=Link.DATA||paired==null||!MessageDigest.isEqual(paired,remote)||start<0)return;
            if(live){
                synchronized(this){if(projection==null||index!=0||start!=0||liveStarted)return; liveStarted=true;}
                mirror=true;
                out.writeLong(-1);out.flush();
                new Mirror().stream(projection,sound,out,()->running);
            }else{
                if(index<0||index>=items.size())return;
                sendFile(items.get(index),start,out);
            }
        }catch(Exception e){
            if(mirror&&running)finishCast("Mirror ended. "+message(e));
        }finally{
            sockets.remove(s);
            if(control&&running)finishCast("Receiver disconnected.");
        }
    }
    private boolean liveStarted;
    void sendFile(Uri uri,long start,DataOutputStream out)throws IOException{
        try(android.content.res.AssetFileDescriptor afd=getContentResolver().openAssetFileDescriptor(uri,"r")){
            if(afd==null)throw new FileNotFoundException();
            long length=afd.getLength();
            if(length>=0&&start>length)throw new EOFException();
            try(InputStream in=afd.createInputStream()){
                long left=start;
                while(left>0){
                    long skipped=in.skip(left);
                    if(skipped<=0)throw new EOFException("Unable to seek");
                    left-=skipped;
                }
                out.writeLong(length<0?-1:length-start);
                byte[] b=new byte[65536];
                int n;
                while(running&&(n=in.read(b))!=-1)out.write(b,0,n);
                out.flush();
            }
        }
    }
    @Override public void onDestroy(){
        running=false;
        current=null;
        ui.removeCallbacksAndMessages(null);
        workers.shutdownNow();
        new Thread(()->{
            Link.close(server);
            for(SSLSocket s:sockets)Link.close(s);
        }).start();
        if(projection!=null)projection.stop();
        if(wake!=null&&wake.isHeld())wake.release();
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
