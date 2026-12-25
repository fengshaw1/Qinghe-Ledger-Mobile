package cn.qinghe.ledger;
import java.sql.*;
import java.io.*;
import java.time.*;
import java.util.*;
import org.json.*;
import static cn.qinghe.ledger.Ledger.*;

public final class Check {
    static class TestDb implements Database {
        final Connection conn;
        TestDb() throws Exception {
            conn=DriverManager.getConnection("jdbc:sqlite::memory:");
            execute("PRAGMA foreign_keys=ON");
        }
        PreparedStatement prepare(String sql,Object... args) throws Exception {
            PreparedStatement s=conn.prepareStatement(sql);
            for(int i=0;i<args.length;i++) s.setObject(i+1,args[i]);
            return s;
        }
        public void execute(String sql,Object... args) throws Exception {
            try(PreparedStatement stmt=prepare(sql,args)){stmt.execute();}
        }
        public JSONArray query(String sql,String... args) throws Exception {
            JSONArray rows=new JSONArray();
            try(PreparedStatement stmt=prepare(sql,(Object[])args);ResultSet rs=stmt.executeQuery()){
                ResultSetMetaData md=rs.getMetaData();
                while(rs.next()){
                    JSONObject o=obj();
                    for(int i=1;i<=md.getColumnCount();i++) o.put(md.getColumnName(i),rs.getObject(i));
                    rows.put(o);
                }
            }
            return rows;
        }
        public void atomic(Job job) throws Exception {
            conn.setAutoCommit(false);
            try {job.run(); conn.commit();} catch(Exception e){conn.rollback();throw e;}
            finally{conn.setAutoCommit(true);}
        }
    }
    static Ledger fresh() throws Exception{
        Ledger l=new Ledger(new TestDb()); l.create(); return l;
    }
    static void check(boolean ok){ if(!ok) throw new AssertionError(); }
    static String category(Ledger l,String kind,String name)throws Exception{
        return l.one("SELECT id FROM categories WHERE kind=? AND name=?",kind,name).getString("id");
    }
    static void run(Ledger l) throws Exception {
        RestoreChecks.run();
        String income=category(l,"income","工资");
        String cat=l.meta().getJSONArray("categories").getJSONObject(0).getString("id");
        String t1=l.newLabel(true,"家人、旅行","🧑‍🤝‍🧑","",false), t2=l.newLabel(true,"小事","#","",false);
        String note="=1,\"第一行\"\r\n次行, 🌼";
        JSONObject record=obj("amount","1.01","kind","expense","day","2026-01-12","category",cat,"tags",new JSONArray().put(t1).put(t2),"note",note,"photos",new JSONArray().put(id()+".jpg"));
        String bill=l.save(record);
        JSONObject range=obj("start","2026-01-01","end","2026-12-31","unit","year");
        check(l.stats(range).getJSONArray("tags").length()==2);
        check(l.stats(range).getJSONObject("overall").getInt("expense")==101);
        l.save(record.put("amount","3.01").put("id",bill));
        try{l.save(record.put("id","").put("kind","income"));throw new AssertionError();}catch(IllegalArgumentException good){}
        l.save(record.put("category",income).put("amount","32").put("note","'abc").put("photos",new JSONArray()));
        check(l.stats(range).getJSONObject("overall").getInt("expense")==301);
        check(l.stats(range).getJSONObject("overall").getInt("income")==3200);
        JSONObject summary=l.stats(range);
        JSONObject day=summary.getJSONArray("daily").getJSONObject(0);
        check(summary.getJSONArray("daily").length()==1&&day.getInt("expenseCount")==1&&day.getInt("expense")==301&&day.getInt("income")==3200);
        StringWriter out=new StringWriter();
        check(new Backup(l).write(out)==2);
        String csv=out.toString();
        check(csv.startsWith("\ufeff")&&!csv.contains(".jpg")&&csv.contains("'=1,"));
        Ledger recover=fresh();
        Backup b=new Backup(recover);
        check(b.read(new StringReader(csv),false).getInt("added")==2);
        check(recover.meta().getInt("count")==0);
        try { b.read(new StringReader(csv+"bad,row\n"),true);throw new AssertionError();}catch(IllegalArgumentException good){}
        check(recover.meta().getInt("count")==0);
        check(b.read(new StringReader(csv),true).getInt("added")==2);
        check(b.read(new StringReader(csv),true).getInt("skipped")==2);
        JSONObject r=recover.list(new JSONObject(range.toString()).put("kind","expense")).getJSONArray("rows").getJSONObject(0);
        check(r.getString("note").equals(note)&&r.getJSONArray("photos").length()==0&&r.getJSONArray("tags").length()==2);
        l.call("delete",obj("id",bill)); check(l.meta().getInt("count")==1);
        check(new Backup(l).read(new StringReader(csv),true).getInt("added")==1);
        l.call("dropLabel",obj("tag",true,"id",t2));
        check(l.stats(range).getJSONArray("tags").length()==1);
        String other=l.newLabel(false,"新分类","🍎","expense",false);
        try{l.call("dropLabel",obj("tag",false,"kind","expense","id",cat,"to",income));throw new AssertionError();}catch(IllegalArgumentException good){}
        l.call("dropLabel",obj("tag",false,"kind","expense","id",cat,"to",other));
        check(Backup.lookup(l.stats(range).getJSONArray("categories")).get(other).getInt("expense")==301);
        for(String bad:new String[]{"0","-1","1.001","4e2","NaN"}){
            try{money(bad); throw new AssertionError();}catch(IllegalArgumentException good){}
        }
        System.out.println("PASS amounts, CRUD, aggregate, tags, category reassignment, BOM/CSV, rollback, idempotent restore, photo exclusion");
        Ledger calendar=fresh();
        JSONObject dayBill=obj("amount","2.10","day","2024-02-29","kind","expense","note","","category",
            calendar.meta().getJSONArray("categories").getJSONObject(0).getString("id"),"tags",new JSONArray(),"photos",new JSONArray());
        String removed=calendar.save(dayBill);
        calendar.save(dayBill);
        calendar.save(dayBill.put("amount","4.99"));
        calendar.save(dayBill.put("kind","income").put("category",category(calendar,"income","工资")).put("day","2024-03-01"));
        calendar.save(dayBill.put("day","2024-03-02").put("kind","expense").put("category",category(calendar,"expense","餐饮")));
        calendar.call("delete",obj("id",removed));
        JSONObject custom=calendar.stats(obj("start","2024-02-29","end","2024-03-01"));
        JSONArray days=custom.getJSONArray("daily");
        check(days.length()==2&&days.getJSONObject(0).getString("day").equals("2024-02-29"));
        check(days.getJSONObject(0).getLong("expense")==709&&days.getJSONObject(0).getInt("expenseCount")==2);
        check(days.getJSONObject(1).getLong("expense")==0&&days.getJSONObject(1).getInt("expenseCount")==0);
        check(custom.getJSONObject("overall").getInt("expense")==709&&custom.getJSONObject("overall").getInt("income")==499);
        try{calendar.stats(obj("start","2024-03-01","end","2024-02-29"));throw new AssertionError();}catch(IllegalArgumentException expected){}
        System.out.println("PASS daily spend, inclusive date range, leap day, deleted bill, income-only day, reversed dates");
        l.db.atomic(()->{
            for(int i=0;i<10000;i++){
                String key=id();
                l.db.execute("INSERT INTO bills VALUES(?,?,?,?,?,?,?,?,?,NULL)",key,i%3==0?"income":"expense",501,"2026-01-12",i%3==0?income:other,"coffee #"+i,"[]",i+1,i+1);
                l.db.execute("INSERT INTO relations VALUES(?,?)",key,t1);
            }
        });
        JSONObject filters=range.put("category",other).put("tag",t1).put("q","COFFEE").put("photo","no").put("kind","expense");
        long start=System.nanoTime();
        JSONObject data=l.list(filters);
        check(data.getJSONArray("days").getJSONObject(0).getInt("n")==6666);
        check(data.getJSONArray("rows").length()==60);
        System.out.println("PASS 10002 records, 6 filters, subtotal + first 60 rows: "+(System.nanoTime()-start)/1000000+" ms (host SQLite)");
        check(l.list(filters.put("offset",6660)).getJSONArray("rows").length()==6);
    }
    public static void main(String[] args) throws Exception {
        Ledger l=fresh();
        if(args.length==0){run(l);return;}
        File dir=new File(".cache/ui-photos"),file=new File(".cache/ui-backup.zip");
        dir.mkdirs();
        RestoreChecks.jpeg(new File(dir,"abcdef01-0000-0000-aaaa-123456789012.jpg"));
        BufferedReader in=new BufferedReader(new InputStreamReader(System.in,"UTF-8"));
        String line;
        while((line=in.readLine())!=null){
            JSONObject request=new JSONObject(line);
            try{
                Archive archive=new Archive(l,dir,RestoreChecks::thumb);
                Object value;
                switch(request.getString("op")){
                    case "testArchive":
                        try(OutputStream out=new FileOutputStream(file)){value=archive.write(out);}
                        l.db.execute("INSERT INTO exports VALUES(?,?,?,1)",id(),System.currentTimeMillis(),"test");
                        break;
                    case "testFresh":l=fresh();value=true;break;
                    case "testPreview":value=archive.read(file,false).put("name","青禾完整备份-测试.zip");break;
                    case "restore":value=archive.read(file,true);break;
                    case "cancelRestore":value=true;break;
                    default:value=l.call(request.getString("op"),request.getJSONObject("p"));
                }
                System.out.println(obj("value",value));
            }catch(Exception e){System.out.println(obj("error",e.toString()));}
        }
    }
}
