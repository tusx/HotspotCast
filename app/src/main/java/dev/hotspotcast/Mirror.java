package dev.hotspotcast;

import android.annotation.SuppressLint;
import android.hardware.display.*;
import android.media.*;
import android.media.projection.MediaProjection;
import android.view.Surface;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.function.BooleanSupplier;

final class Mirror {
    private volatile boolean active;
    private volatile Exception audioError;
    private Transport mux;
    private long epoch;
    private byte[] config=new byte[0];
    private byte[] copy(ByteBuffer buf){
        byte[] b=new byte[buf.remaining()];buf.get(b);return b;
    }
    private byte[] join(byte[] a,byte[] b){
        byte[] out=new byte[a.length+b.length];
        System.arraycopy(a,0,out,0,a.length);System.arraycopy(b,0,out,a.length,b.length);return out;
    }
    private void drain(MediaCodec codec,boolean video)throws Exception{
        MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
        int slot=codec.dequeueOutputBuffer(info,video?12000:0);
        if(slot==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED&&video){
            MediaFormat fmt=codec.getOutputFormat();
            if(fmt.containsKey("csd-0")){
                config=copy(fmt.getByteBuffer("csd-0"));
                if(fmt.containsKey("csd-1"))config=join(config,copy(fmt.getByteBuffer("csd-1")));
            }
        }
        if(slot<0)return;
        try{
            ByteBuffer b=codec.getOutputBuffer(slot);
            if(b==null||info.size<=0)return;
            b.position(info.offset);b.limit(info.offset+info.size);
            byte[] data=copy(b);
            if((info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)!=0){
                if(video)config=data;
                return;
            }
            if(video&&(info.flags&MediaCodec.BUFFER_FLAG_KEY_FRAME)!=0)data=join(config,data);
            long now=System.nanoTime()/1000-epoch;
            long stamp=info.presentationTimeUs-epoch;
            if(Math.abs(stamp-now)>2_000_000L)stamp=now;
            mux.frame(video,data,Math.max(0,stamp));
        }finally{codec.releaseOutputBuffer(slot,false);}
    }
    @SuppressLint("MissingPermission")
    private void sound(MediaProjection p){
        AudioRecord record=null;
        MediaCodec codec=null;
        try{
            AudioPlaybackCaptureConfiguration c=new AudioPlaybackCaptureConfiguration.Builder(p)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build();
            AudioFormat f=new AudioFormat.Builder().setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build();
            record=new AudioRecord.Builder().setAudioFormat(f).setBufferSizeInBytes(49152).setAudioPlaybackCaptureConfig(c).build();
            MediaFormat a=MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC,48000,2);
            a.setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            a.setInteger(MediaFormat.KEY_BIT_RATE,128000);
            codec=MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            codec.configure(a,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);codec.start();
            record.startRecording();
            while(active){
                int i=codec.dequeueInputBuffer(8000);
                if(i>=0){
                    ByteBuffer buffer=codec.getInputBuffer(i);buffer.clear();
                    int n=record.read(buffer,Math.min(4096,buffer.capacity()),AudioRecord.READ_BLOCKING);
                    if(n<0)throw new IOException("Audio capture failed. Try video only.");
                    codec.queueInputBuffer(i,0,n,System.nanoTime()/1000-n*1000000L/192000,0);
                }
                drain(codec,false);
            }
        }catch(Exception e){audioError=e;}
        finally{if(record!=null)record.release();if(codec!=null)codec.release();}
    }
    void stream(MediaProjection p,boolean audio,OutputStream out,BooleanSupplier running)throws Exception{
        MediaCodec video=MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        Surface surface=null;
        VirtualDisplay display=null;
        Frames frames=null;
        try{
            MediaFormat fmt=MediaFormat.createVideoFormat("video/avc",1280,720);
            fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            fmt.setInteger(MediaFormat.KEY_BIT_RATE,4000000);
            fmt.setInteger(MediaFormat.KEY_FRAME_RATE,30);
            fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);
            if(android.os.Build.VERSION.SDK_INT>=29){
                fmt.setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER,30f);
                fmt.setInteger(MediaFormat.KEY_MAX_B_FRAMES,0);
            }
            video.configure(fmt,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
            surface=video.createInputSurface();
            video.start();
            epoch=System.nanoTime()/1000;
            mux=new Transport(new BufferedOutputStream(out,32768),audio);
            frames=new Frames(surface);
            display=p.createVirtualDisplay("HotspotCast",1280,720,240,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,frames.input,null,null);
            if(display==null)throw new IOException("Screen capture unavailable");
            active=true;
            if(audio)new Thread(()->sound(p),"Playback capture").start();
            while(running.getAsBoolean()){
                if(audioError!=null)throw audioError;
                drain(video,true);
                frames.draw();
            }
        }finally{
            active=false;
            if(display!=null)display.release();
            if(frames!=null)frames.close();
            if(surface!=null)surface.release();
            video.release();
        }
    }
}
