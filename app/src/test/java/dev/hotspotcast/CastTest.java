package dev.hotspotcast;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.util.Arrays;

public class CastTest {
    @Test public void addressScope() throws Exception {
        assertEquals("192.168.44.1",Link.ipv4(" 192.168.44.1 "));
        for(String bad:new String[]{"example.org","8.8.8.8","10.0.1.777","172.40.0.1","","10.0.0.1:5555","10.00.01.02"})
            assertThrows(IOException.class,()->Link.ipv4(bad));
    }
    @Test public void compareBothPeers() throws Exception {
        byte[] a={1,2},b={3,4},c={5,6};
        String code=Link.code(a,b);
        assertTrue(code.matches("[0-9]{4} [0-9]{4}"));
        assertNotEquals(code,Link.code(a,c));
        assertNotEquals(code,Link.code(c,b));
    }
    @Test public void packetBoundariesAndCounters() throws Exception {
        for(boolean audio:new boolean[]{false,true}){
            ByteArrayOutputStream sink=new ByteArrayOutputStream();
            Transport ts=new Transport(sink,audio);
            for(int i=0;i<500;i++)ts.frame(!audio||i%2==0,new byte[i+1],i*21000L);
            byte[] stream=sink.toByteArray();
            assertEquals(0,stream.length%188);
            int[] counts=new int[259];
            for(int i=0;i<stream.length;i+=188){
                assertEquals(71,stream[i]);
                int pid=((stream[i+1]&31)<<8)|(stream[i+2]&255);
                assertEquals(counts[pid]++&15,stream[i+3]&15);
                if(pid==0||pid==256){
                    int crc=-1;
                    for(int k=i+5;k<i+8+(stream[i+7]&255);k++){
                        crc^=stream[k]<<24;
                        for(int j=0;j<8;j++)crc=(crc<<1)^((crc<0)?0x04c11db7:0);
                    }
                    assertEquals(0,crc);
                }
            }
            assertTrue(counts[0]>1&&counts[256]>1&&counts[257]>1);
            assertEquals(audio,counts[258]>0);
        }
    }
}
