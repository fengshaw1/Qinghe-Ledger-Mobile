package cn.qinghe.ledger;
import java.security.KeyPair;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.SocketFactory;
import javax.net.ssl.*;
import okhttp3.*;
import org.json.*;
import static cn.qinghe.ledger.DeskProtocol.*;
import static cn.qinghe.ledger.Ledger.*;

/** All state changes and ledger reads are serialized on the app's database worker. */
final class DeskLink {
    interface Ports {
        SocketFactory route(String ip)throws Exception;
        KeyPair keys(String alias,boolean create)throws Exception;
        void drop(String alias);
        String read()throws Exception;
        void save(String state)throws Exception;
        void event(JSONObject state);
    }
    private final Ports ports;
    private final DesktopReads reader;
    private final ExecutorService worker;
    private final ScheduledExecutorService clock=Executors.newSingleThreadScheduledExecutor();
    private static final int[] RETRY={1,2,5,15,30,60};
    private static final String UNKNOWN="审批结果待核实。请查询原申请，勿重复扫码";
    private static final String OFFLINE="电脑暂时离线，请检查同一 Wi-Fi 下的电脑端";
    private static final String BAD="电脑协议不匹配，请检查版本";
    private JSONObject data,offer;
    private String handle="",phase="idle",message="",check="",revision=id();
    private boolean revokedReason;
    private volatile boolean uiVisible;
    private volatile boolean backgroundShareEnabled=true;
    private volatile boolean servicePending;
    private volatile boolean serviceRunning;
    private volatile boolean destroyed;
    private volatile Wire wire;
    private ScheduledFuture<?> timer;
    private int retries;
    private long lastRead;
    DeskLink(Ports ports,Ledger book,ExecutorService worker){
        this.ports=ports;reader=new DesktopReads(book);this.worker=worker;
    }
    private void queue(Runnable r){
        try{worker.execute(r);}catch(RejectedExecutionException ignored){}
    }
    void resume(){onUiForeground();}
    void pause(){onUiBackground();}
    void onUiForeground(){
        if(destroyed)return;
        uiVisible=true;
        queue(()->{
            try{load();if(canRun("session")&&wire==null&&offer==null&&!offlineRetryWaiting())restart();}
            catch(Exception e){status("error","无法读取电脑档案");}
        });
    }
    void onUiBackground(){
        uiVisible=false;
        Wire w=wire;
        if(w!=null&&!canRun(w.mode))w.abort();
        queue(()->{
            boolean uiMode=wire!=null&&!wire.mode.equals("session");
            boolean transientPhase=phase.equals("review")||phase.equals("checking")||phase.equals("approving")||phase.equals("recovering");
            offer=null;handle="";check="";
            if(wire!=null&&!canRun(wire.mode))stop();
            if(!sessionAllowed()){
                stop();
                if(data!=null&&data.has("pending"))status("pending",UNKNOWN);
                else if(!phase.equals("blocked")&&!phase.equals("error"))status("idle","");
                return;
            }
            if(uiMode||transientPhase||(data!=null&&data.has("pending"))){
                stop();
                if(data!=null&&data.has("pending"))status("pending",UNKNOWN);
                else if(!phase.equals("blocked")&&!phase.equals("error"))status("idle","");
                return;
            }
        });
    }
    void setBackgroundShareEnabled(boolean enabled){
        backgroundShareEnabled=enabled;
        if(!enabled&&!uiVisible){
            Wire w=wire;
            if(w!=null&&!canRun(w.mode))w.abort();
            queue(()->{if(!sessionAllowed()){stop();if(!phase.equals("blocked")&&!phase.equals("error"))status("idle","");}});
        }
    }
    void onServiceStarting(){
        if(!destroyed)servicePending=true;
    }
    void onServiceStarted(){
        servicePending=false;serviceRunning=true;
        queue(()->{
            if(!sessionAllowed()||wire!=null||offlineRetryWaiting())return;
            try{
                load();
                if(data.has("pending")){status("pending",UNKNOWN);return;}
                restart();
            }catch(Exception e){status("error","无法读取电脑档案");}
        });
    }
    void cancelServiceStart(){
        servicePending=false;serviceRunning=false;
        Wire w=wire;
        if(w!=null&&!canRun(w.mode))w.abort();
        queue(()->{
            if(!sessionAllowed()){
                stop();
                if(data!=null&&data.has("pending"))status("pending",UNKNOWN);
                else if(!phase.equals("blocked")&&!phase.equals("error")&&!phase.equals("pending"))status("idle","");
            }
        });
    }
    void onServiceStopped(String reason){
        servicePending=false;serviceRunning=false;
        if(reason.equals("background_disabled")&&uiVisible)return;
        if(reason.equals("revoked"))return;
        Wire w=wire;
        if(w!=null)w.abort();
        queue(()->{
            if(reason.equals("session_ended")){stop();return;}
            stop();offer=null;handle="";check="";
            if(reason.equals("disconnect")||reason.equals("forget")){status("idle","");return;}
            if(!phase.equals("pending")&&!phase.equals("blocked")&&!phase.equals("error"))status("idle","");
        });
    }
    void disconnectActive(){queue(this::disconnectActiveNow);}
    void disconnectActiveNow(){
        try{
            load();stop();offer=null;handle="";check="";lastRead=0;retries=0;
            commit(copy().put("active",""));
            status("idle","");
        }catch(Exception e){status("error",e instanceof IllegalArgumentException?e.getMessage():"无法断开连接");}
    }
    void destroy(){
        destroyed=true;uiVisible=false;servicePending=false;serviceRunning=false;
        Wire w=wire;if(w!=null)w.abort();
        clock.shutdownNow();
        queue(()->{stop();offer=null;handle="";check="";});
    }
    boolean isUiVisible(){return uiVisible;}
    boolean isServiceRunning(){return serviceRunning;}
    private boolean sessionAllowed(){return !destroyed&&(uiVisible||(backgroundShareEnabled&&(serviceRunning||servicePending)));}
    private boolean canRun(String mode){return !destroyed&&(mode.equals("session")?sessionAllowed():uiVisible);}
    private boolean offlineRetryWaiting(){return wire==null&&phase.equals("offline")&&timer!=null&&!timer.isDone();}
    private void load()throws Exception{
        if(data==null)data=new JSONObject(ports.read());
    }
    private JSONObject copy()throws Exception{return new JSONObject(data.toString());}
    private void commit(JSONObject next)throws Exception{
        try{ports.save(next.toString());}catch(Exception e){throw new IllegalArgumentException("档案保存失败，请检查存储空间后再试");}
        data=next;
    }
    private JSONObject find(String id)throws Exception{
        JSONArray hosts=data.getJSONArray("hosts");
        for(int i=0;i<hosts.length();i++)if(hosts.getJSONObject(i).getString("id").equals(id))return hosts.getJSONObject(i);
        return null;
    }
    private JSONObject card(JSONObject h)throws Exception{
        return obj("label",h.getString("label"),"ip",address(h.getString("direct")),
            "fingerprint",shortPin(h.getString("hostPin")),"id",h.optString("id",""),"revoked",h.optBoolean("revoked"));
    }
    JSONObject state()throws Exception{
        load();
        JSONArray cards=new JSONArray(),hosts=data.getJSONArray("hosts");
        for(int i=0;i<hosts.length();i++)cards.put(card(hosts.getJSONObject(i)));
        JSONObject result=obj("phase",phase,"message",message,"hosts",cards,"active",data.optString("active",""),
            "check",check,"lastRead",lastRead);
        if(offer!=null)result.put("preview",card(offer).put("handle",handle).put("expiresAt",offer.getLong("expiresAt")));
        if(data.has("pending"))result.put("pending",card(data.getJSONObject("pending")));
        if(revokedReason)result.put("reason","revoked");
        return result;
    }
    boolean hasActiveHost(String id)throws Exception{
        load();
        return id.equals(data.optString("active",""));
    }
    private void status(String phase,String message){
        this.phase=phase;this.message=message;
        revokedReason=phase.equals("error")&&message.contains("撤销");
        try{ports.event(state());}catch(Exception ignored){}
    }
    private void stop(){
        if(timer!=null)timer.cancel(false);
        Wire old=wire;wire=null;
        if(old!=null)old.abort();
        check="";
    }
    private void restart()throws Exception{
        if(!sessionAllowed())return;
        if(data.has("pending")){status("pending",UNKNOWN);return;}
        JSONObject active=find(data.optString("active",""));
        if(active==null||active.optBoolean("revoked")){status("idle","");return;}
        if(active.optBoolean("blocked")){status("blocked",IDENTITY);return;}
        begin("session",active);
    }
    JSONObject review(String raw,boolean paste)throws Exception{
        load();
        require(uiVisible&&offer==null&&!data.has("pending"),"请先处理当前配对申请");
        JSONObject parsed=DeskProtocol.offer(raw,paste,System.currentTimeMillis());
        stop();
        offer=parsed;handle=id();
        status("review","");
        return state();
    }
    JSONObject command(String op,JSONObject p)throws Exception{
        load();
        if(op.equals("desk.state"))return state();
        if(op.equals("desk.review"))return review(p.getString("code"),true);
        if(!op.equals("desk.disconnect")&&!op.equals("desk.forget"))require(uiVisible,"请返回应用");
        String key=p.optString("id","");
        switch(op){
        case "desk.confirm":{
            require(offer!=null&&phase.equals("review")&&handle.equals(key),"这次预览已失效");
            require(System.currentTimeMillis()<offer.getLong("expiresAt"),EXPIRED);
            JSONObject target=obj("hostPin",offer.getString("hostPin"),"label",offer.getString("label"),
                "direct",offer.getString("direct"),"alias","qinghe."+id(),"requestId",random(16));
            begin("pair",target);
            break;
        }
        case "desk.cancel":
            if(offer==null&&!(wire!=null&&wire.mode.equals("query")))return state();
            if(offer!=null&&!handle.equals(key))return state();
            stop();offer=null;handle="";restart();break;
        case "desk.recover":
            require(data.has("pending")&&wire==null,"当前没有待核实的申请");
            begin("query",data.getJSONObject("pending"));break;
        case "desk.abandon":{
            require(data.has("pending")&&wire==null,"请先结束当前操作");
            JSONObject next=copy();
            String alias=next.getJSONObject("pending").getString("alias");
            next.remove("pending");commit(next);ports.drop(alias);
            restart();break;
        }
        case "desk.connect":case "desk.disconnect":case "desk.forget":{
            require(offer==null&&!data.has("pending"),"请先结束配对");
            JSONObject h=find(key);
            require(h!=null,"未找到这台电脑");
            boolean connect=op.equals("desk.connect"),forget=op.equals("desk.forget");
            boolean active=key.equals(data.optString("active",""));
            require(!connect||!h.optBoolean("revoked"),"请重新配对");
            JSONObject next=copy();
            if(forget){
                JSONArray hosts=next.getJSONArray("hosts");
                for(int i=0;i<hosts.length();i++)if(hosts.getJSONObject(i).getString("id").equals(key)){hosts.remove(i);break;}
            }
            if(connect&&h.optBoolean("blocked")){
                JSONArray hosts=next.getJSONArray("hosts");
                for(int i=0;i<hosts.length();i++)if(hosts.getJSONObject(i).getString("id").equals(key))hosts.getJSONObject(i).remove("blocked");
            }
            if(connect||active)next.put("active",connect?key:"");
            if(connect||active)stop();
            commit(next);
            if(connect||active){lastRead=0;retries=0;}
            if(forget&&h.has("alias"))ports.drop(h.getString("alias"));
            if(connect)restart();
            else if(active)status("idle","");
            else if(forget&&wire==null&&data.optString("active","").isEmpty())status("idle","");
            else status(phase,message);
            break;
        }
        default:throw new IllegalArgumentException("未知操作");
        }
        return state();
    }
    private void begin(String mode,JSONObject h){
        stop();
        if(!canRun(mode))return;
        Wire w=new Wire(mode,h);wire=w;
        status(mode.equals("session")?"connecting":mode.equals("query")?"recovering":"checking","");
        try{
            String origin=h.getString("direct");
            SocketFactory route=ports.route(address(origin));
            OkHttpClient client=client(route,h.getString("hostPin"));
            if(!canRun(mode)||w.closed)return;
            w.client=client;
            w.socket=client.newWebSocket(new Request.Builder().url(origin+PATH).build(),w);
            if(w.closed||!canRun(mode)){w.abort();return;}
            timer=clock.schedule(()->queue(()->failed(w,"连接超时，请检查电脑是否在线",false)),25,TimeUnit.SECONDS);
        }catch(Exception e){failed(w,e instanceof IllegalArgumentException?ROUTE:OFFLINE,false);}
    }
    private void failed(Wire w,String reason,boolean permanent){
        if(wire!=w||!canRun(w.mode))return;
        stop();offer=null;handle="";
        if(data.has("pending")){status("pending",permanent?reason:UNKNOWN);return;}
        if(!w.mode.equals("session")){status("error",reason);return;}
        if(permanent){
            if(reason.equals(IDENTITY)){
                try{w.host.put("blocked",true);commit(copy());}catch(Exception ignored){}
            }
            status("blocked",reason);return;
        }
        int delay=RETRY[Math.min(retries++,RETRY.length-1)];
        status("offline",reason+"，"+delay+" 秒后重试");
        timer=clock.schedule(()->queue(()->{
            if(wire==null&&canRun("session")&&phase.equals("offline")){
                try{restart();}catch(Exception e){status("error","请手动重连");}
            }
        }),delay,TimeUnit.SECONDS);
    }
    private void approved(Wire w,String device)throws Exception{
        require(device.matches("[A-Za-z0-9_-]{1,96}"),BAD);
        JSONObject h=new JSONObject(w.host.toString()),next=copy();
        JSONArray hosts=next.getJSONArray("hosts");
        String hostId=id(),oldAlias="";
        for(int i=0;i<hosts.length();i++){
            JSONObject old=hosts.getJSONObject(i);
            if(old.getString("hostPin").equals(h.getString("hostPin"))){
                hostId=old.getString("id");oldAlias=old.optString("alias","");hosts.remove(i);break;
            }
        }
        h.remove("requestId");h.put("deviceId",device).put("id",hostId);
        hosts.put(h);next.remove("pending");next.put("active",hostId);
        status("saving","");
        commit(next);
        if(!oldAlias.isEmpty())ports.drop(oldAlias);
        stop();offer=null;handle="";lastRead=0;retries=0;
        restart();
    }
    private void revoked(Wire w)throws Exception{
        JSONObject next=copy();JSONArray hosts=next.getJSONArray("hosts");
        for(int i=0;i<hosts.length();i++){
            JSONObject h=hosts.getJSONObject(i);
            if(h.getString("id").equals(w.host.getString("id"))){
                h.put("revoked",true);h.remove("alias");h.remove("deviceId");break;
            }
        }
        String alias=w.host.getString("alias");
        stop();ports.drop(alias);
        try{commit(next.put("active",""));}finally{status("error","电脑已撤销授权，请重新配对");}
    }
    void changed(){
        revision=id();
        Wire w=wire;
        try{if(w!=null&&w.step.equals("online"))w.send(obj("op","changed","revision",revision));}
        catch(Exception e){failed(w,OFFLINE,false);}
    }
    final class Wire extends WebSocketListener {
        final String mode,clientNonce=random(32);
        final JSONObject host;
        final AtomicInteger queued=new AtomicInteger();
        volatile WebSocket socket;
        volatile OkHttpClient client;
        volatile boolean closed;
        String step="open",probe;
        Wire(String mode,JSONObject host){this.mode=mode;this.host=host;}
        void abort(){
            closed=true;
            if(socket!=null)socket.cancel();
            if(client!=null){client.connectionPool().evictAll();client.dispatcher().executorService().shutdown();}
        }
        boolean live(){return canRun(mode)&&!closed&&wire==this;}
        void send(JSONObject frame)throws Exception{
            if(!live()||!socket.send(frame.toString()))throw new java.io.IOException();
        }
        @Override public void onOpen(WebSocket socket,Response response){
            queue(()->{
                if(!live())return;
                try{
                    step="challenge";
                    send(obj("op","hello","v",1,"mode",mode,"client",clientNonce,"scope",SCOPE));
                }catch(Exception e){failed(this,OFFLINE,false);}
            });
        }
        // Frames have at most one nested params object. Bound nesting before JSON parsing.
        private boolean shallow(String text){
            int depth=0;boolean quoted=false;
            for(int i=0;i<text.length();i++){
                char c=text.charAt(i);
                if(quoted&&c=='\\'){i++;continue;}
                if(c=='"'){quoted=!quoted;continue;}
                if(quoted)continue;
                if(c=='['||c==']'||c=='/'||c=='#'||c==39)return false;
                if(c=='{'&&++depth>2)return false;
                if(c=='}'&&--depth<0)return false;
            }
            return !quoted&&depth==0;
        }
        @Override public void onMessage(WebSocket socket,String text){
            if(!live())return;
            if(text.length()>4096||!shallow(text)||queued.incrementAndGet()>8){abort();queue(()->failed(this,BAD,true));return;}
            queue(()->{
                try{
                    if(live())accept(new JSONObject(text));
                }catch(Exception e){failed(this,e instanceof IllegalArgumentException?e.getMessage():BAD,true);}
                finally{queued.decrementAndGet();}
            });
        }
        @Override public void onMessage(WebSocket socket,okio.ByteString data){abort();queue(()->failed(this,BAD,true));}
        @Override public void onClosing(WebSocket s,int code,String reason){s.close(1000,null);queue(()->failed(this,OFFLINE,false));}
        @Override public void onFailure(WebSocket s,Throwable error,Response r){
            boolean identity=error instanceof SSLPeerUnverifiedException||error instanceof SSLHandshakeException;
            queue(()->failed(this,identity?IDENTITY:OFFLINE,identity));
        }
        private void accept(JSONObject m)throws Exception{
            String op=m.getString("op");
            boolean session=mode.equals("session"),pair=mode.equals("pair");
            if(session&&!step.equals("challenge")&&op.equals("revoked")){revoked(this);return;}
            if(step.equals("challenge")){
                require(op.equals("challenge")&&m.getInt("v")==1&&SCOPE.equals(m.getString("scope"))&&
                    clientNonce.equals(m.getString("client"))&&token(m.getString("nonce"),32),BAD);
                if(pair)require(offer.getLong("expiresAt")>System.currentTimeMillis(),EXPIRED);
                String alias=host.getString("alias");
                try{
                    KeyPair keys;
                    try{keys=ports.keys(alias,pair);}
                    catch(Exception e){throw new IllegalArgumentException("设备密钥不可用，请检查系统安全存储或重新配对");}
                    JSONObject proof=proof(host,mode,clientNonce,m.getString("nonce"),pair?offer.getString("inviteId"):"",keys);
                    if(!session)check=verification(proof);
                    if(pair){
                        if(!live())return;
                        require(offer.getLong("expiresAt")>System.currentTimeMillis(),EXPIRED);
                        commit(copy().put("pending",host));
                    }
                    step="result";
                    if(!session)status(pair?"approving":"recovering","");
                    send(proof);
                }finally{if(pair&&!data.has("pending"))ports.drop(alias);}
                return;
            }
            if(step.equals("result")&&!session){
                require(host.getString("requestId").equals(m.getString("requestId")),BAD);
                if(op.equals("pending"))return;
                if(op.equals("refused")||op.equals("expired")||op.equals("unknown")){
                    JSONObject next=copy();next.remove("pending");commit(next);ports.drop(host.getString("alias"));
                    failed(this,op.equals("expired")?EXPIRED:op.equals("unknown")?"电脑未找到原申请，请核实后重新配对":"电脑未批准这次配对",true);
                    return;
                }
                require(op.equals("approved")&&SCOPE.equals(m.getString("scope")),BAD);
                approved(this,m.getString("deviceId"));return;
            }
            if(step.equals("result")&&session){
                require(op.equals("authenticated")&&host.getString("deviceId").equals(m.getString("deviceId"))&&SCOPE.equals(m.getString("scope")),BAD);
                probe=random(16);step="health";send(obj("op","ping","id",probe));return;
            }
            if(step.equals("health")){
                require(op.equals("pong")&&probe.equals(m.getString("id")),BAD);
                if(timer!=null)timer.cancel(false);
                retries=0;step="online";
                send(obj("op","ready","revision",revision));status("online","");return;
            }
            require(step.equals("online")&&session&&op.equals("read"),BAD);
            String request=m.getString("id");
            require(request.matches("[A-Za-z0-9_-]{1,64}"),BAD);
            JSONObject reply=obj("op","result","id",request,"revision",revision);
            try{
                if(m.has("revision")&&!revision.equals(m.getString("revision")))throw new IllegalArgumentException("STALE");
                JSONObject result=reader.query(m.getString("method"),m.getJSONObject("params"));
                if(result.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>4194304)throw new IllegalArgumentException("LIMIT");
                reply.put("data",result);
            }catch(Exception e){
                String code=e.getMessage();
                reply.put("error",code!=null&&code.matches("STALE|DENIED|RANGE|LIMIT")?code:"INVALID");
            }
            send(reply);
            if(reply.has("data")){
                long now=System.currentTimeMillis();
                if(now-lastRead>=1000){lastRead=now;status("online","");}
            }
        }
    }
}
