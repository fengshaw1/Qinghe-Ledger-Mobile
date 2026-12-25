package cn.qinghe.ledger;

import java.io.*;
import java.net.*;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
import java.util.*;
import java.util.concurrent.*;
import javax.net.SocketFactory;
import org.json.*;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.qrcode.QRCodeWriter;
import static java.nio.charset.StandardCharsets.UTF_8;
import static cn.qinghe.ledger.Check.*;
import static cn.qinghe.ledger.Ledger.*;
import static cn.qinghe.ledger.DeskProtocol.*;

/** Desktop-only test ports. The only socket destination is a loopback fixture. */
public final class DeskChecks implements DeskLink.Ports {
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    final Map<String,KeyPair> map=new HashMap<>();
    final int port;
    String state="{\"hosts\":[]}";
    int dials;
    DeskChecks(int port){this.port=port;}
    public String read(){return state;}
    public void save(String v){check(!v.contains("inviteId")&&!v.contains("privateKey"));state=v;}
    public void drop(String name){map.remove(name);}
    public KeyPair keys(String name,boolean create)throws Exception{
        if(create){
            KeyPairGenerator gen=KeyPairGenerator.getInstance("EC");
            gen.initialize(new ECGenParameterSpec("secp256r1"));
            map.put(name,gen.generateKeyPair());
        }
        return map.get(name);
    }
    public void event(JSONObject state){System.out.println(state);}
    public SocketFactory route(String ip){
        check(ip.equals("192.168.1.22"));
        dials++;
        return new SocketFactory(){
            public Socket createSocket(){return new Socket(){
                @Override public void connect(SocketAddress endpoint,int timeout)throws IOException{
                    super.connect(new InetSocketAddress("127.0.0.1",port),timeout);
                }
            };}
            public Socket createSocket(String h,int p){throw new AssertionError();}
            public Socket createSocket(String h,int p,InetAddress addr,int l){throw new AssertionError();}
            public Socket createSocket(InetAddress h,int p){throw new AssertionError();}
            public Socket createSocket(InetAddress h,int p,InetAddress addr,int l){throw new AssertionError();}
        };
    }
    static String link(JSONObject o){return PREFIX+b64(o.toString().getBytes(UTF_8));}
    static void reject(String input,boolean paste,long now)throws Exception{
        try{offer(input,paste,now);throw new AssertionError();}catch(IllegalArgumentException expected){}
    }
    static void unit()throws Exception{
        long now=System.currentTimeMillis();
        JSONObject o=obj("v",1,"aud","qinghe.mobile","label","测试电脑","direct","wss://192.168.1.22:48631",
            "hostPin",digest("test".getBytes(UTF_8)),"inviteId",random(16),"expiresAt",now+120000,"relay",false);
        String code=link(o),raw=code.substring(PREFIX.length());
        check(offer(code,false,now).getString("label").equals("测试电脑"));
        check(offer(raw,true,now).getLong("expiresAt")==now+120000);
        reject(raw,false,now);reject(code,false,now+120000);reject(code,true,now-1);
        reject(code+"&code="+raw,true,now);reject(code+"#",false,now);reject(code+"=",false,now);
        reject("https://example.test/download",false,now);
        reject(PREFIX+b64(o.toString().replace("\"v\":1","\"v\":1,\"v\":1").getBytes(UTF_8)),true,now);
        reject("a".repeat(2050),true,now);
        for(String bad:new String[]{"ws://192.168.1.22:48631","wss://127.0.0.1:48631","wss://8.8.8.8:48631",
            "wss://name.local:48631","wss://192.168.1.22:48631/","wss://10.1.2.3:80","wss://192.168.001.22:48631"})
            reject(link(new JSONObject(o.toString()).put("direct",bad)),true,now);
        reject(link(new JSONObject(o.toString()).put("relay",true)),true,now);
        reject(link(new JSONObject(o.toString()).put("aud","desklink-demo.mobile")),true,now);
        reject(link(new JSONObject(o.toString()).put("v",2)),true,now);
        var qr=new QRCodeWriter().encode(code,BarcodeFormat.QR_CODE,720,720);
        byte[] bytes=new byte[720*720];
        for(int y=0;y<720;y++)for(int x=0;x<720;x++)bytes[720*y+x]=(byte)(qr.get(x,y)?0:255);
        check(code.equals(QrReader.decode(bytes,720,720)));
        Ledger l=fresh();DesktopReads reads=new DesktopReads(l);
        JSONObject p=obj("start","2026-01-01","end","2026-12-31");
        for(int i=0;i<31;i++)l.save(obj("kind","expense","amount","0.01","note","x","category",category(l,"expense","餐饮"),
            "day","2026-02-01","tags",new JSONArray(),"photos",new JSONArray().put(id()+".jpg")));
        JSONObject first=reads.query("ledger.bills",p);
        check(first.getInt("next")==30&&!first.toString().contains(".jpg")&&first.getJSONArray("rows").length()==30);
        check(reads.query("ledger.bills",p.put("offset",30)).getJSONArray("rows").length()==1);
        check(reads.query("ledger.stats",p).getJSONObject("overall").getLong("expense")==31);
        for(String op:new String[]{"delete","save","restore","ledger.delete","sql","desk.state","photos"}){
            try{reads.query(op,p);throw new AssertionError();}catch(IllegalArgumentException e){check(e.getMessage().equals("DENIED"));}
        }
        System.out.println("PASS QR image recognition, strict invitations, expiry, LAN policy, read shapes, pagination, forbidden operations");
    }
    public static void main(String[] args)throws Exception{
        if(args.length==0){unit();return;}
        DeskChecks ports=new DeskChecks(Integer.parseInt(args[0]));
        Ledger l=fresh();
        String tag=l.newLabel(true,"通勤","🚇","",false);
        JSONObject record=obj("kind","expense","amount","12.34","note","测试备注","category",category(l,"expense","交通"),
            "day","2026-04-16","tags",new JSONArray().put(tag),"photos",new JSONArray().put(id()+".jpg"));
        l.save(record);
        DeskLink d=new DeskLink(ports,l,ports.worker);d.resume();
        BufferedReader in=new BufferedReader(new InputStreamReader(System.in,UTF_8));
        String line;
        while((line=in.readLine())!=null){
            JSONObject m=new JSONObject(line);String op=m.getString("op");
            if(op.equals("quit"))break;
            if(op.equals("pause")){d.pause();continue;}
            if(op.equals("resume")){d.resume();continue;}
            ports.worker.submit(()->{
                if(op.equals("change")){l.save(record);d.changed();return true;}
                if(op.equals("inspect")){System.out.println(obj("phase","inspect","dials",ports.dials,"keys",ports.map.size()));return true;}
                try{d.command("desk."+op,m);}catch(IllegalArgumentException e){System.out.println(obj("phase","invalid"));}
                return true;
            }).get();
        }
        d.destroy();ports.worker.shutdown();ports.worker.awaitTermination(2,TimeUnit.SECONDS);
    }
}
