package cn.qinghe.ledger;
import android.content.Context;
import android.net.*;
import android.security.keystore.*;
import android.util.AtomicFile;
import java.io.*;
import java.net.*;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
import javax.net.SocketFactory;
import static java.nio.charset.StandardCharsets.UTF_8;
import static cn.qinghe.ledger.DeskProtocol.ROUTE;

abstract class AndroidDesk implements DeskLink.Ports {
    private final ConnectivityManager networks;
    private final AtomicFile store;
    AndroidDesk(Context ctx){
        networks=ctx.getSystemService(ConnectivityManager.class);
        store=new AtomicFile(new File(ctx.getNoBackupFilesDir(),"computers.json"));
    }
    public String read()throws IOException{
        try{return new String(store.readFully(),UTF_8);}
        catch(FileNotFoundException e){if(store.getBaseFile().exists())throw e;return "{\"hosts\":[]}";}
    }
    public void save(String data)throws IOException{
        FileOutputStream out=store.startWrite();
        try{out.write(data.getBytes(UTF_8));store.finishWrite(out);}
        catch(IOException e){store.failWrite(out);throw e;}
        if(!read().equals(data))throw new IOException();
    }
    public SocketFactory route(String ip)throws Exception{
        Network n=networks.getActiveNetwork();
        NetworkCapabilities caps=n==null?null:networks.getNetworkCapabilities(n);
        if(caps==null||!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)||
            !(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)))
            throw new IllegalArgumentException(ROUTE);
        LinkProperties props=networks.getLinkProperties(n);
        InetAddress dst=InetAddress.getByName(ip);
        if(props!=null){
            for(LinkAddress addr:props.getLinkAddresses())if(addr.getAddress().equals(dst))throw new IllegalArgumentException(ROUTE);
            for(RouteInfo r:props.getRoutes()){
                if(!r.hasGateway()&&r.getDestination().getPrefixLength()>=8&&r.matches(dst))return n.getSocketFactory();
            }
        }
        throw new IllegalArgumentException(ROUTE);
    }
    private KeyStore store()throws Exception{
        KeyStore keys=KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);return keys;
    }
    public KeyPair keys(String alias,boolean create)throws Exception{
        if(!alias.matches("qinghe\\.[0-9a-f-]{36}"))throw new InvalidKeyException();
        if(create){
            KeyPairGenerator g=KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC,"AndroidKeyStore");
            g.initialize(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1")).setDigests(KeyProperties.DIGEST_SHA256).build());
            return g.generateKeyPair();
        }
        KeyStore keys=store();
        if(!keys.containsAlias(alias))throw new InvalidKeyException();
        return new KeyPair(keys.getCertificate(alias).getPublicKey(),(PrivateKey)keys.getKey(alias,null));
    }
    public void drop(String alias){
        try{if(alias.matches("qinghe\\.[0-9a-f-]{36}"))store().deleteEntry(alias);}catch(Exception ignored){}
    }
}
