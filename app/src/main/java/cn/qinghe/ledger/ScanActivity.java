package cn.qinghe.ledger;
import android.app.Activity;
import android.content.Intent;
import android.graphics.*;
import android.hardware.Camera;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.util.List;
import java.util.concurrent.*;

/** Back camera only. Frames stay in memory and are released on pause. */
@SuppressWarnings("deprecation")
public final class ScanActivity extends Activity implements SurfaceHolder.Callback {
    private final ExecutorService decoder=Executors.newSingleThreadExecutor();
    private SurfaceView view;
    private FrameLayout stage;
    private Camera camera;
    private boolean active,available,finished;
    private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density);}
    private TextView text(String s,int size){
        TextView v=new TextView(this);v.setText(s);v.setGravity(Gravity.CENTER);
        v.setTextSize(size);v.setTextColor(Color.WHITE);v.setPadding(dp(18),dp(12),dp(18),dp(12));return v;
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setStatusBarColor(Color.BLACK);getWindow().setNavigationBarColor(Color.BLACK);
        getWindow().getDecorView().setSystemUiVisibility(0);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(0xff101c19);
        root.setPadding(0,dp(28),0,dp(26));
        root.addView(text("扫描电脑配对码",20));
        stage=new FrameLayout(this);
        view=new SurfaceView(this);stage.addView(view);
        stage.addView(new View(this){
            final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c){
                float x=getWidth()/2f,y=getHeight()/2f,r=Math.min(x,y)*.8f;
                p.setStyle(Paint.Style.FILL);p.setColor(0x85051a15);
                c.drawRect(0,0,getWidth(),y-r,p);c.drawRect(0,y+r,getWidth(),getHeight(),p);
                c.drawRect(0,y-r,x-r,y+r,p);c.drawRect(x+r,y-r,getWidth(),y+r,p);
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(2));p.setColor(0xff9ff9cf);
                c.drawRoundRect(x-r,y-r,x+r,y+r,dp(10),dp(10),p);
            }
        });
        root.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
        root.addView(text("将青禾电脑版的二维码对准框内，保持清晰",14));
        TextView cancel=text("取消扫码",16);cancel.setOnClickListener(v->finish());root.addView(cancel);
        setContentView(root);
        view.getHolder().addCallback(this);
    }
    @Override public void surfaceCreated(SurfaceHolder holder){available=true;start();}
    @Override public void surfaceDestroyed(SurfaceHolder holder){available=false;release();}
    @Override public void surfaceChanged(SurfaceHolder h,int f,int w,int height){}
    @Override protected void onResume(){super.onResume();active=true;start();}
    @Override protected void onPause(){active=false;release();super.onPause();}
    @Override protected void onDestroy(){decoder.shutdownNow();super.onDestroy();}
    private void release(){
        Camera c=camera;camera=null;
        if(c!=null){
            try{c.setPreviewCallback(null);c.stopPreview();}catch(RuntimeException ignored){}
            c.release();
        }
    }
    private void failed(){
        finished=true;release();setResult(RESULT_FIRST_USER);finish();
    }
    private void start(){
        if(!available||!active||camera!=null||finished)return;
        try{
            Camera.CameraInfo info=new Camera.CameraInfo();
            int i=0;
            for(;i<Camera.getNumberOfCameras();i++){
                Camera.getCameraInfo(i,info);
                if(info.facing==Camera.CameraInfo.CAMERA_FACING_BACK)break;
            }
            if(i==Camera.getNumberOfCameras()){failed();return;}
            camera=Camera.open(i);
            Camera.Parameters p=camera.getParameters();
            Camera.Size size=p.getPreviewSize();
            for(Camera.Size v:p.getSupportedPreviewSizes()){
                if(Math.abs(v.width-1280)+Math.abs(v.height-720)<Math.abs(size.width-1280)+Math.abs(size.height-720))size=v;
            }
            int w=size.width,h=size.height;
            p.setPreviewSize(w,h);p.setPreviewFormat(ImageFormat.NV21);
            List<String> focus=p.getSupportedFocusModes();
            if(focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            else if(focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO))p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO);
            camera.setParameters(p);
            int rotation=(info.orientation-getWindowManager().getDefaultDisplay().getRotation()*90+360)%360;
            camera.setDisplayOrientation(rotation);
            int vw=rotation%180==0?w:h,vh=rotation%180==0?h:w;
            float scale=Math.max(stage.getWidth()/(float)vw,stage.getHeight()/(float)vh);
            if(scale>0)view.setLayoutParams(new FrameLayout.LayoutParams(Math.round(vw*scale),Math.round(vh*scale),Gravity.CENTER));
            camera.setPreviewDisplay(view.getHolder());
            camera.setErrorCallback((code,c)->{if(camera==c)failed();});
            camera.startPreview();frame(camera,w,h);
        }catch(Exception e){failed();}
    }
    private void frame(Camera source,int w,int h){
        if(!active||source!=camera||finished)return;
        try{
            source.setOneShotPreviewCallback((bytes,c)->{
                if(camera!=c||!active||finished)return;
                decoder.execute(()->{
                    String code=QrReader.decode(bytes,w,h);
                    runOnUiThread(()->{
                        if(camera!=c||!active||finished)return;
                        if(code==null){view.postDelayed(()->frame(c,w,h),100);return;}
                        finished=true;release();
                        setResult(RESULT_OK,new Intent().putExtra("code",code.length()<=2048?code:""));finish();
                    });
                });
            });
        }catch(RuntimeException e){failed();}
    }
}
