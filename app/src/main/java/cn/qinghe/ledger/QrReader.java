package cn.qinghe.ledger;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.util.Collections;

final class QrReader {
    static String decode(byte[] pixels,int width,int height){
        if(pixels==null||pixels.length<width*height)return null;
        PlanarYUVLuminanceSource y=new PlanarYUVLuminanceSource(pixels,width,height,0,0,width,height,false);
        try{
            return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(y)),
                Collections.singletonMap(DecodeHintType.TRY_HARDER,Boolean.TRUE)).getText();
        }catch(ReaderException|RuntimeException ignored){return null;}
    }
}
