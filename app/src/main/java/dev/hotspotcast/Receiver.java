package dev.hotspotcast;

import android.net.Uri;
import androidx.media3.common.*;
import androidx.media3.datasource.*;
import java.io.*;
import java.security.MessageDigest;
import javax.net.ssl.SSLSocket;

final class Receiver implements Closeable {
    final String ip;
    volatile boolean active=true;
    volatile String status="Connecting…";
    volatile int count=-1;
    private volatile SSLSocket control;
    private Link tls;
    private byte[] sender;
    Receiver(String ip){this.ip=ip;}
    void pair(Runnable ready,Runnable disconnected){
        try{
            tls=new Link();
            try(SSLSocket sock=tls.connect(Link.ipv4(ip),null)){
                control=sock;
                if(!active)return;
                sender=Link.peer(sock);
                Link.request(sock,Link.PAIR,0,0);
                status="Check both screens and approve on the phone.\n"+Link.code(sender,tls.identity);
                sock.setSoTimeout(55000);
                DataInputStream in=new DataInputStream(sock.getInputStream());
                int n=in.readInt();
                if(n<0||n>250)throw new IOException("Invalid playlist.");
                count=n;
                if(active)ready.run();
                sock.setSoTimeout(20000);
                while(active){
                    sock.getOutputStream().write(1);
                    if(in.read()!=1)break;
                    Thread.sleep(4000);
                }
            }
        }catch(Exception e){
            status=count<0?"Couldn’t pair. Check the hotspot, phone address and approval.":"Sender disconnected.";
        }finally{
            if(active)disconnected.run();
        }
    }
    @Override public void close(){active=false;new Thread(()->Link.close(control)).start();}
    final class Source extends BaseDataSource {
        Source(){super(true);}
        SSLSocket socket;
        InputStream stream;
        Uri uri;
        boolean opened;
        long remaining;
        @Override public Uri getUri(){return uri;}
        @Override public long open(DataSpec spec)throws IOException{
            transferInitializing(spec);
            uri=spec.uri;
            int index=Integer.parseInt(uri.getLastPathSegment());
            socket=tls.connect(ip,sender);
            Link.request(socket,Link.DATA,index,spec.position);
            DataInputStream in=new DataInputStream(socket.getInputStream());
            socket.setSoTimeout(18000);
            remaining=in.readLong();
            if(remaining < -1)throw new IOException("Invalid size");
            if(spec.length!=C.LENGTH_UNSET)remaining=remaining<0?spec.length:Math.min(spec.length,remaining);
            stream=in;opened=true;
            transferStarted(spec);
            return remaining;
        }
        @Override public int read(byte[] b,int offset,int length)throws IOException{
            if(length==0)return 0;
            if(remaining==0)return C.RESULT_END_OF_INPUT;
            int n=stream.read(b,offset,remaining<0?length:(int)Math.min(remaining,length));
            if(n==-1){if(remaining>0)throw new EOFException();return C.RESULT_END_OF_INPUT;}
            if(remaining>0)remaining-=n;
            bytesTransferred(n);return n;
        }
        @Override public void close(){
            Link.close(socket);socket=null;uri=null;stream=null;
            if(opened){opened=false;transferEnded();}
        }
    }
}
