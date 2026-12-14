package dev.hotspotcast;

import java.io.*;
import java.net.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
import javax.net.ssl.*;
import okhttp3.tls.HeldCertificate;

/** Ephemeral mutual TLS. Initial identities are verified by comparing a short
 * code on both devices. All data connections pin both full certificates. */
final class Link {
    static final int PORT = 43872, VERSION = 0x48430101;
    static final int PAIR=1, DATA=2;
    final SSLContext context;
    final byte[] identity;
    Link() throws Exception {
        HeldCertificate ephemeral = new HeldCertificate.Builder().commonName("HotspotCast").ecdsa256().build();
        identity = ephemeral.certificate().getEncoded();
        KeyStore keys = KeyStore.getInstance(KeyStore.getDefaultType());
        keys.load(null, null);
        char[] password="ephemeral".toCharArray();
        keys.setKeyEntry("session", ephemeral.keyPair().getPrivate(),password,new X509Certificate[]{ephemeral.certificate()});
        KeyManagerFactory km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        km.init(keys,password);
        // No public CA is involved. Only data sockets matching the paired identity are accepted.
        X509TrustManager selfSigned = new X509TrustManager() {
            public void checkClientTrusted(X509Certificate[] c,String a) throws java.security.cert.CertificateException { check(c); }
            public void checkServerTrusted(X509Certificate[] c,String a) throws java.security.cert.CertificateException { check(c); }
            public X509Certificate[] getAcceptedIssuers(){ return new X509Certificate[0]; }
            void check(X509Certificate[] c) throws java.security.cert.CertificateException {
                if(c.length!=1) throw new java.security.cert.CertificateException("Unexpected chain");
                try { c[0].verify(c[0].getPublicKey()); }
                catch(GeneralSecurityException e) { throw new java.security.cert.CertificateException(e); }
            }
        };
        context=SSLContext.getInstance("TLS");
        context.init(km.getKeyManagers(),new TrustManager[]{selfSigned},null);
    }
    SSLServerSocket listen() throws IOException {
        SSLServerSocket s=(SSLServerSocket)context.getServerSocketFactory().createServerSocket();
        s.setReuseAddress(true);
        s.setNeedClientAuth(true);
        s.bind(new InetSocketAddress(PORT),5);
        return s;
    }
    SSLSocket connect(String host, byte[] expected) throws IOException {
        SSLSocket s=(SSLSocket)context.getSocketFactory().createSocket();
        try {
            s.connect(new InetSocketAddress(host,PORT),5000);
            s.setSoTimeout(10000);
            s.startHandshake();
            if(expected!=null && !MessageDigest.isEqual(expected, peer(s))) throw new IOException("Sender changed. Pair again.");
            return s;
        } catch(IOException e){ s.close(); throw e; }
    }
    static byte[] peer(SSLSocket s) throws IOException {
        try { return s.getSession().getPeerCertificates()[0].getEncoded(); }
        catch(GeneralSecurityException e){ throw new IOException(e); }
    }
    static String code(byte[] sender,byte[] receiver) throws GeneralSecurityException {
        MessageDigest h=MessageDigest.getInstance("SHA-256");
        h.update(sender);
        byte[] digest=h.digest(receiver);
        long n=0;
        for(int i=0;i<5;i++) n=(n<<8)|(digest[i]&255);
        return String.format(Locale.US,"%04d %04d",(n/10000)%10000,n%10000);
    }
    static void request(SSLSocket s,int op,int item,long offset) throws IOException {
        DataOutputStream out=new DataOutputStream(s.getOutputStream());
        out.writeInt(VERSION); out.writeByte(op); out.writeInt(item); out.writeLong(offset); out.flush();
    }
    static String ipv4(String input) throws IOException {
        String[] p=input.trim().split("\\.",-1);
        if(p.length!=4) throw new IOException("Enter the phone’s Wi-Fi address.");
        for(String b:p) if(!b.matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(b)>255)
            throw new IOException("Check the phone’s Wi-Fi address.");
        InetAddress addr=InetAddress.getByName(input.trim());
        if(!addr.isSiteLocalAddress() && !addr.isLinkLocalAddress() && !addr.isLoopbackAddress())
            throw new IOException("Use a local address on your hotspot.");
        return addr.getHostAddress();
    }
    static String addresses(){
        List<String> ips=new ArrayList<>();
        try {
            for(NetworkInterface n:Collections.list(NetworkInterface.getNetworkInterfaces())){
                if(!n.isUp()||n.isLoopback()) continue;
                for(InetAddress a:Collections.list(n.getInetAddresses()))
                    if(a instanceof Inet4Address && a.isSiteLocalAddress() && !n.getName().startsWith("rmnet"))
                        ips.add(a.getHostAddress());
            }
        }catch(Exception ignored){}
        return ips.isEmpty()?"Use your hotspot’s gateway address":String.join("   /   ",ips);
    }
    static void close(Closeable c){ if(c!=null) try{c.close();}catch(IOException ignored){} }
}
