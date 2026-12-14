package dev.hotspotcast;

import java.io.*;
import java.util.Arrays;

/** Single-program MPEG-TS with Annex B AVC and optional 48 kHz stereo AAC-LC. */
final class Transport {
    private final OutputStream out;
    private final boolean audio;
    private final int[] counter = new int[259];
    private final byte[] packet = new byte[188];
    private long nextTable = -1;
    Transport(OutputStream out,boolean audio) {this.out=out;this.audio=audio;}
    private void header(int pid,boolean first,int mode){
        Arrays.fill(packet,(byte)0xff);
        packet[0]=0x47;
        packet[1]=(byte)((first?64:0)|(pid>>8));
        packet[2]=(byte)pid;
        packet[3]=(byte)(mode|(counter[pid]++ & 15));
    }
    private void section(int pid,int... data)throws IOException{
        header(pid,true,16);
        packet[4]=0;
        int crc=-1, p=5;
        for(int x:data){
            packet[p++]=(byte)x;
            crc^=x<<24;
            for(int j=0;j<8;j++)crc=(crc<<1)^((crc<0)?0x04c11db7:0);
        }
        for(int i=3;i>=0;i--)packet[p++]=(byte)(crc>>>(i*8));
        out.write(packet);
    }
    private void tables()throws IOException{
        section(0,0,176,13,0,1,193,0,0,0,1,225,0);
        if(audio)section(256,2,176,23,0,1,193,0,0,225,1,240,0,27,225,1,240,0,15,225,2,240,0);
        else section(256,2,176,18,0,1,193,0,0,225,1,240,0,27,225,1,240,0);
    }
    synchronized void frame(boolean video,byte[] data,long us)throws IOException{
        if(us>=nextTable){tables();nextTable=us+300000;}
        long pts=us*9/100+9000;
        ByteArrayOutputStream payload=new ByteArrayOutputStream(data.length+24);
        int n=data.length+7;
        int len=video?0:n+8;
        payload.write(new byte[]{0,0,1,(byte)(video?224:192),(byte)(len>>8),(byte)len,(byte)128,(byte)128,5,
                (byte)(33|((pts>>29)&14)),(byte)(pts>>22),(byte)(1|(pts>>14)),(byte)(pts>>7),(byte)(1|(pts<<1))});
        if(video)payload.write(new byte[]{0,0,0,1,9,(byte)240});
        else payload.write(new byte[]{(byte)255,(byte)241,76,(byte)(128|(n>>11)),(byte)(n>>3),(byte)((n<<5)|31),(byte)252});
        payload.write(data);
        byte[] pes=payload.toByteArray();
        int pos=0;
        while(pos<pes.length){
            boolean pcr=video&&pos==0;
            int bytes=Math.min(pes.length-pos,pcr?176:184);
            header(video?257:258,pos==0,bytes==184?16:48);
            if(bytes<184){
                packet[4]=(byte)(183-bytes);
                if(bytes<183)packet[5]=(byte)(pcr?16:0);
                if(pcr){
                    long t=pts-9000;
                    packet[6]=(byte)(t>>25);packet[7]=(byte)(t>>17);packet[8]=(byte)(t>>9);
                    packet[9]=(byte)(t>>1);packet[10]=(byte)((t<<7)|126);packet[11]=0;
                }
            }
            System.arraycopy(pes,pos,packet,188-bytes,bytes);
            out.write(packet);pos+=bytes;
        }
        out.flush();
    }
}
