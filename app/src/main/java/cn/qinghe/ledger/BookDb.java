package cn.qinghe.ledger;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.*;
import org.json.*;

final class BookDb extends SQLiteOpenHelper implements Ledger.Database {
    BookDb(Context context){ super(context,"qinghe.db",null,2); }
    @Override public void onConfigure(SQLiteDatabase db){db.setForeignKeyConstraintsEnabled(true);}
    private SQLiteDatabase creating;
    @Override public void onCreate(SQLiteDatabase db){
        creating=db;
        try{new Ledger(this).create();} catch(Exception e){throw new IllegalStateException(e);}
        finally{creating=null;}
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion){
        if(oldVersion!=1||newVersion!=2) throw new IllegalStateException("数据库版本不兼容，请更新应用");
        creating=db;
        try{new Ledger(this).upgradeV1();} catch(Exception e){throw new IllegalStateException(e);}
        finally{creating=null;}
    }
    @Override public JSONArray query(String sql,String... args) throws JSONException {
        JSONArray rows=new JSONArray();
        try(Cursor c=(creating==null?getReadableDatabase():creating).rawQuery(sql,args)){
            String[] names=c.getColumnNames();
            while(c.moveToNext()){
                JSONObject row=new JSONObject();
                for(int i=0;i<names.length;i++){
                    if(c.isNull(i)) continue;
                    if(c.getType(i)==Cursor.FIELD_TYPE_INTEGER) row.put(names[i],c.getLong(i));
                    else row.put(names[i],c.getString(i));
                }
                rows.put(row);
            }
        }
        return rows;
    }
    @Override public void execute(String sql,Object... args){
        SQLiteDatabase db=creating==null?getWritableDatabase():creating;
        if(args.length==0) db.execSQL(sql); else db.execSQL(sql,args);
    }
    @Override public void atomic(Ledger.Job job) throws Exception {
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try{job.run();db.setTransactionSuccessful();}finally{db.endTransaction();}
    }
}
