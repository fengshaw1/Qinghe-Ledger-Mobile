package cn.qinghe.ledger;

import android.annotation.SuppressLint;
import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.webkit.*;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.json.*;
import java.io.*;
import java.nio.charset.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import static cn.qinghe.ledger.Ledger.*;

public final class MainActivity extends Activity {
    private static final int PHOTO=1,CAPTURE=2,SAVE=3,LOAD=4,FULL=5,SCAN=6;
    private static final String HOST="qinghe.invalid";
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private WebView web;
    private FrameLayout frame;
    private TextView launchMessage;
    private volatile boolean connected=false;
    private DeskLink desk;
    private String incoming;
    private boolean resumed;
    private BookDb db;
    private Ledger book;
    private File pictures,snapshot;
    private SharedPreferences prefs;
    private volatile String draft="",camera="",restored="",mode="auto",color="jade";
    private boolean ready=false;
    private final List<String> pending=new ArrayList<>();

    @SuppressLint("SetJavaScriptEnabled")
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        db=new BookDb(getApplicationContext());
        book=new Ledger(db);
        desk=new DeskLink(new AndroidDesk(this){
            public void event(JSONObject state){emit("desk",state);}
        },book,worker);
        receiveLink(getIntent());
        prefs=getSharedPreferences("view",MODE_PRIVATE);
        mode=prefs.getString("mode","auto");
        color=prefs.getString("color","jade");
        pictures=new File(getFilesDir(),"photos");
        pictures.mkdirs();
        snapshot=new File(getCacheDir(),"restore.tmp");
        if(state!=null){
            restored=state.getString("draft","");
            camera=state.getString("camera","");
        }
        frame=new FrameLayout(this);
        web=new WebView(this);
        frame.addView(web);
        launchMessage=new TextView(this);
        launchMessage.setGravity(Gravity.CENTER);
        launchMessage.setTextSize(16);
        launchMessage.setText("正在打开青禾记账…");
        launchMessage.setVisibility(View.GONE);
        frame.addView(launchMessage);
        setContentView(frame);
        if(Build.VERSION.SDK_INT>=30){
            getWindow().setDecorFitsSystemWindows(false);
            frame.setOnApplyWindowInsetsListener((v,insets)->{
                Insets a=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(a.left,a.top,a.right,a.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        colors();
        WebSettings s=web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setBlockNetworkLoads(true);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setTextZoom(100);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient(){
            @Override public void onReceivedError(WebView w, WebResourceRequest request, WebResourceError error){
                if(request.isForMainFrame())showLaunchFailure();
            }
            @Override public boolean shouldOverrideUrlLoading(WebView w, WebResourceRequest r){return true;}
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest req){
                Uri u=req.getUrl();
                if("https".equals(u.getScheme())&&HOST.equals(u.getAuthority())){
                    String path=u.getPath();
                    try{
                        if(path!=null&&path.matches("/(thumb-|photo-)[0-9a-f-]{36}\\.jpg")){
                            String name=path.substring(1).replace("photo-","");
                            return new WebResourceResponse("image/jpeg",null,new FileInputStream(new File(pictures,name)));
                        }
                        if(path!=null&&path.matches("/[a-z]+\\.(html|js|css)")){
                            String mime=path.endsWith(".js")?"application/javascript":path.endsWith(".css")?"text/css":"text/html";
                            return new WebResourceResponse(mime,"utf-8",getAssets().open(path.substring(1)));
                        }
                    }catch(IOException ignored){}
                }
                return new WebResourceResponse("text/plain","UTF-8",404,"Missing",null,new ByteArrayInputStream(new byte[0]));
            }
        });
        web.addJavascriptInterface(new Native(),"Phone");
        worker.execute(()->{
            File[] list=getCacheDir().listFiles();
            if(list!=null) for(File f:list) if((f.getName().startsWith("Qinghe-")||f.getName().startsWith("capture-")||f.equals(snapshot))&&
                f.lastModified()<System.currentTimeMillis()-86400000L) f.delete();
            cleanupPictures();
        });
        web.postDelayed(()->{
            if(!ready&&!isDestroyed())launchMessage.setVisibility(View.VISIBLE);
        },700);
        web.postDelayed(this::showLaunchFailure,12000);
        web.loadUrl("https://"+HOST+"/index.html");
    }
    private void showLaunchFailure(){
        if(ready||isFinishing()||isDestroyed())return;
        launchMessage.setText("暂时无法打开账本\n\n点此重试");
        launchMessage.setOnClickListener(v->recreate());
        launchMessage.setVisibility(View.VISIBLE);
    }
    private void cleanupPictures(){
        try{
            File[] files=pictures.listFiles();
            if(files==null||files.length==0)return;
            Set<String> used=new HashSet<>();
            JSONArray rows=db.query("SELECT photos FROM bills WHERE photos<>'[]'");
            for(int i=0;i<rows.length();i++){
                JSONArray photos=new JSONArray(rows.getJSONObject(i).getString("photos"));
                for(int j=0;j<photos.length();j++)used.add(photos.getString(j));
            }
            for(File f:files){
                String name=f.getName().replace("thumb-","");
                if(!used.contains(name)&&!restored.contains(name)&&f.lastModified()<System.currentTimeMillis()-86400000L) f.delete();
            }
        }catch(Exception ignored){}
    }
    private boolean night(){
        return mode.equals("dark")||mode.equals("auto")&&
            (getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
    }
    private void colors(){
        boolean dark=night();
        int bg=Color.parseColor(dark?"#101816":"#F6F8F7");
        frame.setBackgroundColor(bg);
        web.setBackgroundColor(bg);
        launchMessage.setBackgroundColor(bg);
        launchMessage.setTextColor(Color.parseColor(dark?"#87DFBF":"#06705C"));
        Window window=getWindow();
        if(Build.VERSION.SDK_INT>=30){
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
            int flags=WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS|WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
            WindowInsetsController controller=window.getInsetsController();
            if(controller!=null) controller.setSystemBarsAppearance(dark?0:flags,flags);
        } else {
            window.setStatusBarColor(bg);
            window.setNavigationBarColor(bg);
            window.getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }
    @Override public void onConfigurationChanged(Configuration newConfig){
        super.onConfigurationChanged(newConfig);
        colors();
        emit("theme",night());
    }
    private void js(String code){
        runOnUiThread(()->{
            if(isFinishing()||isDestroyed())return;
            if(ready) web.evaluateJavascript(code,null);
            else pending.add(code);
        });
    }
    // A request always has a live caller, even while the first view is loading.
    // Only unsolicited events (e.g. a camera result after recreation) need to wait.
    private void answer(int seq,boolean ok,Object result){
        String code="receive("+seq+","+ok+","+encode(result)+")";
        runOnUiThread(()->{
            if(!isFinishing()&&!isDestroyed())web.evaluateJavascript(code,null);
        });
    }
    private static String encode(Object value){
        if(value==null)return "null";
        String s=value instanceof String?JSONObject.quote((String)value):String.valueOf(value);
        return s.replace("\u2028","\\u2028").replace("\u2029","\\u2029");
    }
    private void emit(String name,Object value){js("nativeEvent("+encode(name)+","+encode(value)+")");}
    private String reason(Exception e){
        if(e instanceof IllegalArgumentException&&e.getMessage()!=null&&e.getMessage().matches(".*[\\u4e00-\\u9fff].*"))return e.getMessage();
        if(e instanceof IOException||e instanceof SecurityException) return "读写失败，请检查文件和剩余存储空间";
        return "操作未完成，请检查数据后重试";
    }
    private final class Native {
        @JavascriptInterface public String startup(){
            try{return obj("mode",mode,"color",color,"dark",night(),"draft",restored).toString();}
            catch(Exception e){return "{}";}
        }
        @JavascriptInterface public void remember(String s){draft=s; }
        @JavascriptInterface public void init(){connected=true;}
        @JavascriptInterface public void failed(){runOnUiThread(MainActivity.this::showLaunchFailure);}
        @JavascriptInterface public void shown(){
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                ready=true;
                launchMessage.setVisibility(View.GONE);
                for(String code:pending)web.evaluateJavascript(code,null);
                pending.clear();
            });
        }
        @JavascriptInterface public void call(int seq,String op,String data){
            if(!connected){answer(seq,false,"账本尚未连接");return;}
            worker.execute(()->{
                try{
                    JSONObject p=new JSONObject(data);
                    Object result;
                    if(op.startsWith("desk.")){
                        answer(seq,true,desk.command(op,p));return;
                    }
                    switch(op){
                    case "settings":
                        mode=p.getString("mode");color=p.getString("color");
                        prefs.edit().putString("mode",mode).putString("color",color).apply();
                        runOnUiThread(()->colors());
                        result=night();break;
                    case "restore":
                        try{result=readBackup(true);desk.changed();}finally{snapshot.delete();}
                        break;
                    case "cancelRestore":snapshot.delete();result=true;break;
                    case "share":
                        File f=File.createTempFile("Qinghe-"+LocalDate.now()+"-",".csv",getCacheDir());
                        try(OutputStream out=new FileOutputStream(f)){writeBackup(out);}
                        Uri u=ExchangeProvider.uri(f);
                        Intent i=new Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM,u)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        i.setClipData(ClipData.newRawUri("CSV",u));
                        launch(Intent.createChooser(i,"分享账单"),-1);
                        result=true;break;
                    default:
                        result=book.call(op,p);
                        if(op.matches("save|delete|undo|putLabel|dropLabel"))desk.changed();
                    }
                    answer(seq,true,result);
                }catch(Exception e){answer(seq,false,reason(e));}
            });
        }
        @JavascriptInterface public void action(String action){
            switch(action){
            case "photo":
                launch(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("image/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true).putExtra(Intent.EXTRA_LOCAL_ONLY,true),PHOTO);
                break;
            case "camera":case "scan":
                runOnUiThread(()->cameraAction(action.equals("scan")?SCAN:CAPTURE));break;
            case "cameraSettings":
                launch(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())),-1);break;
            case "protect":case "unprotect":
                runOnUiThread(()->{
                    if(action.equals("protect"))getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
                    else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
                });break;
            case "archive":
                launch(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/zip").putExtra(Intent.EXTRA_LOCAL_ONLY,true)
                    .putExtra(Intent.EXTRA_TITLE,"青禾完整备份-"+LocalDate.now()+".zip"),FULL);break;
            case "export":
                launch(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("text/csv").putExtra(Intent.EXTRA_TITLE,"青禾账单-"+LocalDate.now()+".csv"),SAVE);break;
            case "import":
                launch(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                    .putExtra(Intent.EXTRA_LOCAL_ONLY,true),LOAD);break;
            case "exit":runOnUiThread(()->moveTaskToBack(true));break;
            }
        }
    }
    private void cameraAction(int code){
        if(checkSelfPermission(android.Manifest.permission.CAMERA)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{android.Manifest.permission.CAMERA},code);return;
        }
        if(code==SCAN){launch(new Intent(this,ScanActivity.class),SCAN);return;}
        camera="capture-"+id()+".jpg";
        Uri u=ExchangeProvider.uri(new File(getCacheDir(),camera));
        Intent i=new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT,u)
            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri("camera",u));launch(i,CAPTURE);
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){
        super.onRequestPermissionsResult(code,permissions,results);
        if(code!=CAPTURE&&code!=SCAN)return;
        if(results.length>0&&results[0]==android.content.pm.PackageManager.PERMISSION_GRANTED)cameraAction(code);
        else emit("cameraDenied",code==SCAN);
    }
    private void receiveLink(Intent intent){
        if(intent==null||!Intent.ACTION_VIEW.equals(intent.getAction()))return;
        String raw=intent.getDataString();
        incoming=raw!=null&&raw.length()<=2048?raw:"";
        setIntent(new Intent(this,MainActivity.class));
        if(resumed)processIncoming();
    }
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);receiveLink(i);}
    private void processIncoming(){
        if(incoming==null)return;
        String code=incoming;incoming=null;
        worker.execute(()->{
            try{emit("deskOpen",desk.review(code,false));}
            catch(Exception e){emit("error",reason(e));}
        });
    }
    private void launch(Intent i,int code){
        runOnUiThread(()->{
            try{ if(code==-1)startActivity(i); else startActivityForResult(i,code); }
            catch(Exception e){emit("error","没有找到可处理此操作的应用");}
        });
    }
    @Override public void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code==SCAN){
            if(result==RESULT_OK&&data!=null){
                incoming=data.getStringExtra("code");
                if(resumed)processIncoming();
            }else if(result==RESULT_FIRST_USER)emit("error","相机不可用，请粘贴配对码");
            return;
        }
        File capture=camera.isEmpty()?null:new File(getCacheDir(),camera);
        if(code==CAPTURE)camera="";
        if(result!=RESULT_OK){
            if(code==CAPTURE&&capture!=null)capture.delete();
            emit("busy",false);return;
        }
        emit("busy",true);
        worker.execute(()->{
            try{
                Uri uri=data==null?null:data.getData();
                if(code==PHOTO||code==CAPTURE){
                    JSONArray names=new JSONArray();
                    if(code==CAPTURE&&capture!=null){
                        names.put(addPhoto(ImageDecoder.createSource(capture)));
                    } else if(data!=null&&data.getClipData()!=null){
                        ClipData clip=data.getClipData();
                        for(int i=0;i<clip.getItemCount();i++)names.put(selectedPhoto(clip.getItemAt(i).getUri()));
                    } else names.put(selectedPhoto(uri));
                    emit("photos",names);
                }else if(code==SAVE||code==FULL){
                    validateUri(uri);
                    JSONObject report;
                    try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                        if(out==null)throw new IOException();
                        report=code==FULL?archive().write(out):obj("count",writeBackup(out),"full",false);
                    }
                    db.execute("INSERT INTO exports VALUES(?,?,?,?)",id(),System.currentTimeMillis(),uri.toString(),code==FULL?1:0);
                    emit("exported",report);
                }else if(code==LOAD){
                    validateUri(uri);
                    try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(snapshot)){
                        if(in==null)throw new IOException();
                        byte[] buf=new byte[16384];int n;
                        while((n=in.read(buf))!=-1) out.write(buf,0,n);
                    }
                    emit("preview",readBackup(false).put("name",displayName(uri)));
                }
            }catch(Exception e){
                if(code==LOAD){snapshot.delete();emit("importError",reason(e));}
                else if(code==FULL||code==SAVE)emit("exportError",reason(e));
                else emit("error","图片读取失败，请换一张重试");
            }finally{
                if(code==CAPTURE&&capture!=null)capture.delete();
                emit("busy",false);
            }
        });
    }
    private static void validateUri(Uri u){
        require(u!=null&&"content".equals(u.getScheme())&&!"cn.qinghe.ledger.exchange".equals(u.getAuthority()),"请选择有效文件");
    }
    private String selectedPhoto(Uri uri) throws Exception{
        validateUri(uri);
        return addPhoto(ImageDecoder.createSource(getContentResolver(),uri));
    }
    private String addPhoto(ImageDecoder.Source source) throws Exception{
        Bitmap image=ImageDecoder.decodeBitmap(source,(decoder,info,src)->{
            int w=info.getSize().getWidth(),h=info.getSize().getHeight();
            float scale=Math.min(1f,2048f/Math.max(w,h));
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            decoder.setTargetSize(Math.max(1,Math.round(w*scale)),Math.max(1,Math.round(h*scale)));
        });
        String name=id()+".jpg";
        try{
            saveBitmap(image,name,91);
            Bitmap thumb=android.media.ThumbnailUtils.extractThumbnail(image,168,168);
            saveBitmap(thumb,"thumb-"+name,82);
            if(thumb!=image)thumb.recycle();
        }finally{image.recycle();}
        return name;
    }
    private void saveBitmap(Bitmap b,String name,int quality) throws IOException {
        try(OutputStream out=new FileOutputStream(new File(pictures,name))){
            if(!b.compress(Bitmap.CompressFormat.JPEG,quality,out))throw new IOException();
        }
    }
    private int writeBackup(OutputStream out) throws Exception {
        if(out==null)throw new IOException();
        return new Backup(book).write(new BufferedWriter(new OutputStreamWriter(out,StandardCharsets.UTF_8)));
    }
    private String displayName(Uri uri){
        String name=android.provider.OpenableColumns.DISPLAY_NAME;
        try(android.database.Cursor c=getContentResolver().query(uri,new String[]{name},null,null,null)){
            if(c!=null&&c.moveToFirst()&&!c.isNull(0))return c.getString(0);
        }catch(RuntimeException ignored){}
        return "所选文件";
    }
    private Archive archive(){
        return new Archive(book,pictures,(photo,thumb)->{
            BitmapFactory.Options options=new BitmapFactory.Options();
            options.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(photo.getPath(),options);
            require("image/jpeg".equals(options.outMimeType)&&options.outWidth>0&&options.outHeight>0&&
                Math.max(options.outWidth,options.outHeight)<=2048,"图片格式或尺寸异常");
            Bitmap image=BitmapFactory.decodeFile(photo.getPath());
            require(image!=null,"图片解码失败");
            try{
                Bitmap mini=android.media.ThumbnailUtils.extractThumbnail(image,168,168);
                try{saveBitmap(mini,thumb.getName(),82);}
                finally{if(mini!=image)mini.recycle();}
            }finally{image.recycle();}
        });
    }
    private JSONObject readBackup(boolean commit) throws Exception{
        return archive().read(snapshot,commit);
    }
    @Override public void onBackPressed(){if(ready)js("goBack()");else super.onBackPressed();}
    @Override protected void onResume(){
        super.onResume();resumed=true;desk.resume();processIncoming();
        if(ready)emit("resume",true);
    }
    @Override protected void onPause(){resumed=false;desk.pause();super.onPause();}
    @Override public void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        if(draft.length()<180000)out.putString("draft",draft);
        out.putString("camera",camera);
    }
    @Override public void onDestroy(){
        desk.destroy();
        web.removeJavascriptInterface("Phone");
        web.destroy();
        worker.execute(()->db.close());worker.shutdown();
        super.onDestroy();
    }
}
