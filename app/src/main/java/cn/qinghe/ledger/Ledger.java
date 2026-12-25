package cn.qinghe.ledger;

import org.json.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;

/** The same business rules run against Android SQLite and the desktop test database. */
final class Ledger {
    interface Job { void run() throws Exception; }
    interface Database {
        JSONArray query(String sql, String... args) throws Exception;
        void execute(String sql, Object... args) throws Exception;
        void atomic(Job job) throws Exception;
    }
    final Database db;
    static final String[] NAMES={"餐饮","交通","购物","居住","娱乐","医疗","教育","其他"};
    static final String[] ICONS={"🍜","🚇","🛍️","🏠","🎮","💊","📚","🧩"};
    static final String[] INCOME={"工资","奖金","报销","投资收益","兼职","礼金","退款","其他"};
    static final String[] INCOME_ICONS={"💼","🏆","🧾","📈","🛠️","🧧","↩️","💰"};
    static final String PHOTO="[0-9a-f-]{36}\\.jpg";
    static String id(){ return UUID.randomUUID().toString(); }
    static void require(boolean ok, String msg) {
        if(!ok) throw new IllegalArgumentException(msg);
    }
    static JSONObject obj(Object... fields) throws JSONException {
        JSONObject o=new JSONObject();
        for(int i=0;i<fields.length;i+=2) o.put((String)fields[i],fields[i+1]);
        return o;
    }
    Ledger(Database db){ this.db=db; }
    void create() throws Exception {
        db.execute("CREATE TABLE tags(id TEXT PRIMARY KEY,name TEXT NOT NULL UNIQUE,emoji TEXT,color TEXT)");
        db.execute("CREATE TABLE exports(id TEXT PRIMARY KEY,exported_at INTEGER,file_path TEXT,include_images INTEGER DEFAULT 0)");
        tables();
        defaults("expense",NAMES,ICONS);
        defaults("income",INCOME,INCOME_ICONS);
        indexes();
    }
    private void tables() throws Exception {
        db.execute("CREATE TABLE categories(id TEXT PRIMARY KEY,kind TEXT NOT NULL CHECK(kind IN ('expense','income')),name TEXT NOT NULL,emoji TEXT NOT NULL,sort_order INTEGER,is_default INTEGER,historical INTEGER NOT NULL DEFAULT 0,UNIQUE(kind,name),UNIQUE(id,kind))");
        db.execute("CREATE TABLE bills(id TEXT PRIMARY KEY,kind TEXT NOT NULL CHECK(kind IN ('expense','income')),cents INTEGER NOT NULL CHECK(cents>0),day TEXT NOT NULL,category TEXT NOT NULL,note TEXT NOT NULL,photos TEXT NOT NULL,created_at INTEGER NOT NULL,updated_at INTEGER NOT NULL,deleted_at INTEGER,FOREIGN KEY(category,kind) REFERENCES categories(id,kind))");
        db.execute("CREATE TABLE relations(bill TEXT REFERENCES bills(id) ON DELETE CASCADE,tag TEXT REFERENCES tags(id) ON DELETE CASCADE,PRIMARY KEY(bill,tag))");
    }
    private void indexes() throws Exception {
        db.execute("CREATE INDEX bill_dates ON bills(day DESC,created_at DESC,id DESC) WHERE deleted_at IS NULL");
        db.execute("CREATE INDEX bill_categories ON bills(category,day)");
        db.execute("CREATE INDEX tag_bills ON relations(tag,bill)");
    }
    private void defaults(String type,String[] names,String[] icons) throws Exception {
        for(int i=0;i<names.length;i++)
            db.execute("INSERT INTO categories VALUES(?,?,?,?,?,1,0)",id(),type,names[i],icons[i],i);
    }
    // SQLiteOpenHelper wraps the whole upgrade, including user_version, in one transaction.
    void upgradeV1() throws Exception {
        db.execute("ALTER TABLE relations RENAME TO old_relations");
        db.execute("ALTER TABLE bills RENAME TO old_bills");
        db.execute("ALTER TABLE categories RENAME TO old_categories");
        tables();
        db.execute("INSERT INTO categories SELECT id,'expense',name,emoji,sort_order,is_default,0 FROM old_categories ORDER BY rowid");
        defaults("income",INCOME,INCOME_ICONS);
        JSONArray used=db.query("SELECT DISTINCT c.name,c.emoji FROM old_categories c JOIN old_bills b ON c.id=b.category WHERE b.kind='income'");
        for(int i=0;i<used.length();i++){
            JSONObject c=used.getJSONObject(i);
            String name=c.getString("name");
            if(one("SELECT id FROM categories WHERE kind='income' AND name=?",name)==null)
                newLabel(false,name,c.getString("emoji"),"income",legacy("income",name));
        }
        db.execute("INSERT INTO bills SELECT b.id,b.kind,b.cents,b.day,c.id,b.note,b.photos,b.created_at,b.updated_at,b.deleted_at "+
            "FROM old_bills b JOIN old_categories o ON b.category=o.id JOIN categories c ON c.kind=b.kind AND c.name=o.name");
        db.execute("INSERT INTO relations SELECT * FROM old_relations");
        require(one("SELECT (SELECT count(*) FROM bills)=(SELECT count(*) FROM old_bills) AS ok").getInt("ok")==1,"旧账本迁移失败");
        db.execute("DROP TABLE old_relations");
        db.execute("DROP TABLE old_bills");
        db.execute("DROP TABLE old_categories");
        indexes();
    }
    static boolean legacy(String type,String name){
        return type.equals("income")&&!name.equals("其他")&&Arrays.asList(NAMES).contains(name);
    }
    JSONObject one(String sql,String... args) throws Exception {
        return db.query(sql,args).optJSONObject(0);
    }
    static String date(String day){
        try {
            LocalDate d=LocalDate.parse(day);
            require(d.getYear()>=1&&d.getYear()<=9999,"日期超出范围");
            return d.toString();
        } catch(java.time.DateTimeException e){throw new IllegalArgumentException("日期格式有误");}
    }
    static long money(String s){
        require(s.matches("[0-9]{1,10}(\\.[0-9]{1,2})?"),"请输入有效金额，最多两位小数");
        long cents=new BigDecimal(s).movePointRight(2).longValueExact();
        require(cents>0,"金额需要大于零");
        return cents;
    }
    static String kind(String s){
        require(s.equals("income")||s.equals("expense"),"未知的收支类型");
        return s;
    }
    static String title(String name) {
        String n=name.trim();
        require(!n.isEmpty()&&n.length()<=60&&!n.contains("\n")&&!n.contains("\r"),"名称需要 1 至 60 个字符");
        return n;
    }
    static String icon(String s){
        require(s.length()<=32,"请使用一个简短的表情");
        return s.trim();
    }
    JSONObject meta() throws Exception {
        return obj("categories",db.query("SELECT id,kind,name,emoji,historical FROM categories ORDER BY kind,historical,sort_order,rowid"),
            "tags",db.query("SELECT id,name,emoji FROM tags ORDER BY rowid"),
            "count",one("SELECT count(*) AS n FROM bills WHERE deleted_at IS NULL").getLong("n"),
            "range",one("SELECT min(day) AS start,max(day) AS end FROM bills WHERE deleted_at IS NULL"),
            "last",one("SELECT coalesce(max(exported_at),0) AS t FROM exports WHERE include_images=1").getLong("t"));
    }
    Object call(String op,JSONObject p) throws Exception {
        switch(op){
        case "meta": return meta();
        case "list": return list(p);
        case "stats": return stats(p);
        case "save": return save(p);
        case "delete":
            db.execute("UPDATE bills SET deleted_at=?,updated_at=? WHERE id=? AND deleted_at IS NULL",System.currentTimeMillis(),System.currentTimeMillis(),p.getString("id"));
            return true;
        case "undo":
            db.execute("UPDATE bills SET deleted_at=NULL,updated_at=? WHERE id=? AND deleted_at IS NOT NULL",System.currentTimeMillis(),p.getString("id"));
            return true;
        case "putLabel": case "dropLabel":
            return label(op,p);
        default: throw new IllegalArgumentException("不支持此操作");
        }
    }
    String label(String op,JSONObject p) throws Exception {
        boolean tag=p.getBoolean("tag");
        String table=tag?"tags":"categories", key=p.optString("id","");
        String type=tag?"":kind(p.getString("kind"));
        if(!tag&&!key.isEmpty())require(one("SELECT id FROM categories WHERE id=? AND kind=?",key,type)!=null,"分类与收支类型不符");
        if(op.equals("dropLabel")){
            db.atomic(()->{
                if(!tag){
                    String to=p.optString("to","");
                    require(!key.equals(to)&&one("SELECT id FROM categories WHERE id=? AND kind=? AND historical=0",to,type)!=null,"请选择一个保留分类");
                    db.execute("UPDATE bills SET category=?,updated_at=? WHERE category=?",to,System.currentTimeMillis(),key);
                } else {
                    db.execute("UPDATE bills SET updated_at=? WHERE id IN (SELECT bill FROM relations WHERE tag=?)",System.currentTimeMillis(),key);
                }
                db.execute("DELETE FROM "+table+" WHERE id=?",key);
            });
            return key;
        }
        String n=title(p.getString("name")), e=icon(p.getString("emoji"));
        if(!tag && e.isEmpty()) e="📁";
        require((tag?one("SELECT id FROM tags WHERE name=? AND id<>?",n,key):one("SELECT id FROM categories WHERE kind=? AND name=? AND id<>?",type,n,key))==null,"这个名称已经使用了");
        if(!key.isEmpty()){
            db.execute("UPDATE "+table+" SET name=?,emoji=?"+(tag?"":",historical=0")+" WHERE id=?",n,e,key);
            return key;
        }
        return newLabel(tag,n,e,type,false);
    }
    String newLabel(boolean tag,String name,String emoji,String type,boolean historical) throws Exception {
        String key=id();
        if(tag) db.execute("INSERT INTO tags(id,name,emoji) VALUES(?,?,?)",key,name,emoji);
        else db.execute("INSERT INTO categories SELECT ?,?,?,?,coalesce(max(sort_order),0)+1,0,? FROM categories WHERE kind=?",key,kind(type),name,emoji,historical?1:0,type);
        return key;
    }
    String save(JSONObject p) throws Exception {
        boolean fresh=p.optString("id","").isEmpty();
        String key=fresh?id():p.getString("id"), type=kind(p.getString("kind")), day=date(p.getString("day"));
        String cat=p.getString("category"), note=p.getString("note");
        long amount=money(p.getString("amount")), t=System.currentTimeMillis();
        JSONArray photos=p.getJSONArray("photos"), tags=p.getJSONArray("tags");
        for(int i=0;i<photos.length();i++) require(photos.getString(i).matches(PHOTO),"图片文件名有误");
        require(note.length()<=20000,"备注最多 20000 个字符");
        db.atomic(()->{
            require(one("SELECT id FROM categories WHERE id=? AND kind=? AND (historical=0 OR id IN (SELECT category FROM bills WHERE id=?))",cat,type,key)!=null,"请选择对应的收支分类");
            if(fresh) db.execute("INSERT INTO bills VALUES(?,?,?,?,?,?,?,?,?,NULL)",key,type,amount,day,cat,note,photos.toString(),t,t);
            else {
                require(one("SELECT id FROM bills WHERE id=? AND deleted_at IS NULL",key)!=null,"这笔账单已删除");
                db.execute("UPDATE bills SET kind=?,cents=?,day=?,category=?,note=?,photos=?,updated_at=? WHERE id=?",type,amount,day,cat,note,photos.toString(),t,key);
                db.execute("DELETE FROM relations WHERE bill=?",key);
            }
            for(int i=0;i<tags.length();i++)
                db.execute("INSERT OR IGNORE INTO relations VALUES(?,?)",key,tags.getString(i));
        });
        return key;
    }
    static final String TOTALS="coalesce(sum(CASE WHEN b.kind='income' THEN b.cents ELSE 0 END),0) income,"+
        "coalesce(sum(CASE WHEN b.kind='expense' THEN b.cents ELSE 0 END),0) expense,count(*) n";
    static final String FIELDS="b.id,b.day,b.kind,b.category,b.note,b.cents,b.photos,b.created_at,b.updated_at,"+
        "(SELECT group_concat(tag) FROM relations WHERE bill=b.id) AS labels";
    static final String RANGE=" WHERE b.deleted_at IS NULL AND b.day BETWEEN ? AND ?";
    static final String ORDER=" ORDER BY b.day DESC,b.created_at DESC,b.id DESC";
    JSONObject list(JSONObject p) throws Exception {
        List<String> a=new ArrayList<>();
        a.add(date(p.getString("start"))); a.add(date(p.getString("end")));
        String where=RANGE;
        for(String k:new String[]{"kind","category","tag","q"}){
            String value=p.optString(k,"");
            if(!value.isEmpty()){
                if(k.equals("tag")) where+=" AND EXISTS(SELECT 1 FROM relations WHERE bill=b.id AND tag=?)";
                else if(k.equals("q")) where+=" AND instr(lower(b.note),lower(?))>0";
                else where+=" AND b."+k+"=?";
                a.add(value);
            }
        }
        String photo=p.optString("photo","");
        if(photo.equals("yes")) where+=" AND b.photos<>'[]'";
        if(photo.equals("no")) where+=" AND b.photos='[]'";
        int offset=Math.max(0,p.optInt("offset",0));
        String[] args=a.toArray(new String[0]);
        JSONObject result=new JSONObject();
        if(offset==0){
            result.put("days",db.query("SELECT b.day,"+TOTALS+" FROM bills b"+where+" GROUP BY b.day ORDER BY b.day DESC",args));
        }
        JSONArray rows=db.query("SELECT "+FIELDS+" FROM bills b"+where+ORDER+" LIMIT 60 OFFSET "+offset,args);
        for(int i=0;i<rows.length();i++){
            JSONObject b=rows.getJSONObject(i);
            b.put("photos",new JSONArray(b.getString("photos")));
            String labels=b.optString("labels","");
            b.put("tags",labels.isEmpty()?new JSONArray():new JSONArray(Arrays.asList(labels.split(","))));
            b.remove("labels");
        }
        return result.put("rows",rows);
    }
    JSONObject stats(JSONObject p) throws Exception {
        String[] args={date(p.getString("start")),date(p.getString("end"))};
        require(args[0].compareTo(args[1])<=0,"结束日期不能早于开始日期");
        return obj("overall",one("SELECT "+TOTALS+" FROM bills b"+RANGE,args),
            "categories",db.query("SELECT b.category id,"+TOTALS+" FROM bills b"+RANGE+" GROUP BY b.category",args),
            "tags",db.query("SELECT r.tag id,"+TOTALS+" FROM bills b JOIN relations r ON b.id=r.bill"+RANGE+" GROUP BY r.tag",args),
            "daily",db.query("SELECT b.day,"+TOTALS+",sum(CASE WHEN b.kind='expense' THEN 1 ELSE 0 END) expenseCount"+
                " FROM bills b"+RANGE+" GROUP BY b.day ORDER BY b.day",args));
    }
}
