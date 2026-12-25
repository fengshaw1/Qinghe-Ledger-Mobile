package cn.qinghe.ledger;

import java.nio.ByteBuffer;
import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.regex.*;
import javax.net.ssl.*;
import javax.net.SocketFactory;
import java.net.Proxy;
import java.util.concurrent.TimeUnit;
import okhttp3.*;
import org.json.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static cn.qinghe.ledger.Ledger.*;

/** The invitation is a display-only hint until the user confirms and the TLS peer proves its identity. */
final class DeskProtocol {
    static final String PREFIX="qinghe://pair?code=", SCOPE="ledger.read", PATH="/qinghe/v1";
    static final String INVALID="请扫描青禾电脑版配对页的二维码，或粘贴完整配对码";
    static final String EXPIRED="配对码已过期，请在电脑上重新生成";
    static final String ROUTE="仅支持同一局域网内的电脑，请检查 Wi-Fi 和配对码";
    static final String IDENTITY="电脑身份或证书不符，已停止连接。请在电脑上核实";
    private static final SecureRandom RNG=new SecureRandom();
    static String b64(byte[] b){return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
    static String random(int n){byte[] b=new byte[n];RNG.nextBytes(b);return b64(b);}
    static String digest(byte[] b) throws GeneralSecurityException {
        StringBuilder sb=new StringBuilder();
        for(byte x:MessageDigest.getInstance("SHA-256").digest(b))sb.append(String.format(Locale.ROOT,"%02X",x&255));
        return sb.toString();
    }
    static String shortPin(String pin){
        return pin.substring(0,4)+" "+pin.substring(4,8)+" "+pin.substring(8,12)+" "+pin.substring(12,16);
    }
    static boolean token(String s,int size){
        try{return s.length()<=100&&Base64.getUrlDecoder().decode(s).length==size&&b64(Base64.getUrlDecoder().decode(s)).equals(s);}
        catch(IllegalArgumentException e){return false;}
    }
    static String address(String origin){
        Matcher m=Pattern.compile("wss://([0-9]{1,3}(?:\\.[0-9]{1,3}){3}):48631").matcher(origin);
        require(m.matches(),ROUTE);
        String ip=m.group(1);
        String[] parts=ip.split("\\.");
        for(String n:parts)require((n.length()==1||n.charAt(0)!='0')&&Integer.parseInt(n)<=255,ROUTE);
        int b=Integer.parseInt(parts[1]);
        require(ip.startsWith("10.")||ip.startsWith("192.168.")||parts[0].equals("172")&&b>=16&&b<=31,ROUTE);
        require(!parts[3].equals("0")&&!parts[3].equals("255"),ROUTE);
        return ip;
    }
    static JSONObject offer(String raw,boolean paste,long now)throws Exception{
        require(raw.length()<=2048,INVALID);
        String s=raw.trim();
        if(s.startsWith(PREFIX))s=s.substring(PREFIX.length());
        else require(paste,INVALID);
        require(s.matches("[a-zA-Z0-9_-]+"),INVALID);
        String json;
        try{
            byte[] bytes=Base64.getUrlDecoder().decode(s);
            require(s.equals(b64(bytes)),INVALID);
            json=UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        }catch(Exception e){throw new IllegalArgumentException(INVALID);}
        // A compact, flat JSON object with no escapes, unknown keys or duplicate keys.
        require(json.matches("\\{\"[a-zA-Z]+\":(?:\"[^\"\\\\\\p{Cntrl}]*\"|[0-9]{1,14}|false|true)(?:,\"[a-zA-Z]+\":(?:\"[^\"\\\\\\p{Cntrl}]*\"|[0-9]{1,14}|false|true)){7}\\}"),INVALID);
        JSONObject o;
        try{o=new JSONObject(json);}catch(JSONException e){throw new IllegalArgumentException(INVALID);}
        require(o.length()==8,INVALID);
        for(String k:new String[]{"v","aud","inviteId","hostPin","label","direct","expiresAt","relay"})require(o.has(k),INVALID);
        require(Integer.valueOf(1).equals(o.get("v")),"配对版本不一致，请更新青禾记账");
        require("qinghe.mobile".equals(o.get("aud"))&&Boolean.FALSE.equals(o.get("relay")),INVALID);
        for(String k:new String[]{"label","inviteId","hostPin","direct"})require(o.get(k) instanceof String,INVALID);
        String label=o.getString("label");
        require(label.matches("[\\p{L}\\p{N} ._()-]{1,48}")&&label.trim().equals(label),INVALID);
        require(token(o.getString("inviteId"),16)&&o.getString("hostPin").matches("[A-F0-9]{64}"),INVALID);
        require(o.get("expiresAt") instanceof Number,INVALID);
        long expiry=o.getLong("expiresAt");
        require(expiry>now,EXPIRED);
        require(expiry<=now+120000,"配对码时间异常，请核对两端时钟");
        address(o.getString("direct"));
        return o;
    }
    static JSONObject proof(JSONObject record,String mode,String client,String nonce,String invite,KeyPair keys)throws Exception{
        require(token(nonce,32),"电脑验证信息无效");
        String pub=b64(keys.getPublic().getEncoded()), device=record.optString("deviceId","");
        String req=mode.equals("session")?"":record.getString("requestId");
        String body=String.join("\n","qinghe-ledger-v1",mode,record.getString("hostPin"),client,nonce,req,invite,device,SCOPE,pub);
        Signature signer=Signature.getInstance("SHA256withECDSA");
        signer.initSign(keys.getPrivate());
        signer.update(body.getBytes(UTF_8));
        return obj("op","proof","mode",mode,"scope",SCOPE,"client",client,"nonce",nonce,"requestId",req,
            "inviteId",invite,"deviceId",device,"publicKey",pub,"signature",b64(signer.sign()));
    }
    static String verification(JSONObject proof)throws Exception{
        String hash=digest((proof.getString("requestId")+"\n"+proof.getString("publicKey")).getBytes(UTF_8));
        return hash.substring(0,4)+" "+hash.substring(4,8);
    }
    static OkHttpClient client(SocketFactory route,String expected)throws Exception{
        // A pinned, private trust root for this connection only. OkHttp also checks the IP SAN.
        X509TrustManager trust=new X509TrustManager(){
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
            public void checkClientTrusted(X509Certificate[] c,String a)throws CertificateException{throw new CertificateException();}
            public void checkServerTrusted(X509Certificate[] c,String a)throws CertificateException{
                if(c==null||c.length<1)throw new CertificateException();
                c[0].checkValidity();
                try{if(!expected.equals(digest(c[0].getPublicKey().getEncoded())))throw new CertificateException();}
                catch(GeneralSecurityException e){throw new CertificateException(IDENTITY);}
            }
        };
        SSLContext ctx=SSLContext.getInstance("TLS");
        ctx.init(null,new TrustManager[]{trust},null);
        return new OkHttpClient.Builder().socketFactory(route).sslSocketFactory(ctx.getSocketFactory(),trust)
            .proxy(Proxy.NO_PROXY).followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(7,TimeUnit.SECONDS).readTimeout(10,TimeUnit.SECONDS)
            .pingInterval(15,TimeUnit.SECONDS).build();
    }
}
