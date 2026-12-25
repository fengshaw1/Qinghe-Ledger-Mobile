package cn.qinghe.ledger;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

/** Only per-URI grants can reach these short-lived camera/share files. */
public final class ExchangeProvider extends ContentProvider {
    static Uri uri(File f){return new Uri.Builder().scheme("content").authority("cn.qinghe.ledger.exchange").appendPath(f.getName()).build();}
    public boolean onCreate(){return true;}
    private File resolve(Uri u){
        String n=u.getLastPathSegment();
        if(u.getPathSegments().size()!=1||n==null||!n.matches("(capture-[0-9a-f-]{36}\\.jpg|Qinghe-[0-9-]+\\.csv)"))
            throw new SecurityException();
        return new File(getContext().getCacheDir(),n);
    }
    public String getType(Uri u){ return resolve(u).getName().endsWith(".jpg")?"image/jpeg":"text/csv"; }
    public ParcelFileDescriptor openFile(Uri u,String mode) throws FileNotFoundException {
        File f=resolve(u);
        if(!mode.equals("r")&& !f.getName().endsWith(".jpg")) throw new SecurityException();
        return ParcelFileDescriptor.open(f,ParcelFileDescriptor.parseMode(mode));
    }
    public Cursor query(Uri u,String[] cols,String where,String[] args,String order){
        File f=resolve(u);
        if(cols==null) cols=new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
        MatrixCursor cursor=new MatrixCursor(cols);
        Object[] values=new Object[cols.length];
        for(int i=0;i<cols.length;i++){
            if(OpenableColumns.DISPLAY_NAME.equals(cols[i]))values[i]=f.getName();
            if(OpenableColumns.SIZE.equals(cols[i]))values[i]=f.length();
        }
        cursor.addRow(values); return cursor;
    }
    public Uri insert(Uri u, ContentValues v){throw new UnsupportedOperationException();}
    public int update(Uri u,ContentValues v,String s,String[] args){throw new UnsupportedOperationException();}
    public int delete(Uri u,String s,String[] args){throw new UnsupportedOperationException();}
}
