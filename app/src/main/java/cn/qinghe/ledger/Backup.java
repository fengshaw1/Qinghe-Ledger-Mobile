package cn.qinghe.ledger;

import org.json.*;
import java.io.*;
import java.util.*;
import java.math.BigDecimal;
import static cn.qinghe.ledger.Ledger.*;

/** UTF-8 CSV. The human-readable tags column is accompanied by lossless structured tags. */
final class Backup {
    private final Ledger store;
    private final Ledger.Database db;
    private static final List<String> HEADER=Arrays.asList("日期","类型","金额","分类","标签","备注","分类图标","标签详情","账单ID","创建时间","修改时间","青禾版本");
    Backup(Ledger store){ this.store=store; db=store.db; }

    private static String protect(String s){
        if(s.isEmpty()) return s;
        return "'=+-@\t\r\n ＝＋－＠".indexOf(s.charAt(0))>=0?"'"+s:s;
    }
    private static String plain(String s){ return s.startsWith("'")?s.substring(1):s; }
    private static void line(Writer out, List<String> fields) throws IOException {
        boolean first=true;
        for(String value:fields){
            if(!first) out.write(',');
            first=false;
            out.write('"');
            out.write(protect(value).replace("\"","\"\""));
            out.write('"');
        }
        out.write("\r\n");
    }
    static Map<String,JSONObject> lookup(JSONArray a) throws Exception {
        Map<String,JSONObject> values=new HashMap<>();
        for(int i=0;i<a.length();i++){
            JSONObject o=a.getJSONObject(i);
            values.put(o.getString("id"),o);
        }
        return values;
    }
    private static List<String> header(boolean full){
        List<String> h=new ArrayList<>(HEADER);
        if(full)h.add("图片清单");
        return h;
    }
    int write(Writer out) throws Exception {return write(out,null);}
    int write(Writer out,Set<String> pictures) throws Exception {
        JSONObject m=store.meta();
        Map<String,JSONObject> categories=lookup(m.getJSONArray("categories")), tags=lookup(m.getJSONArray("tags"));
        out.write('\ufeff');
        line(out,header(pictures!=null));
        int total=0;
        for(;;){
            JSONArray rows=db.query("SELECT "+FIELDS+" FROM bills b WHERE deleted_at IS NULL"+ORDER+" LIMIT 300 OFFSET "+total);
            for(int i=0;i<rows.length();i++){
                JSONObject b=rows.getJSONObject(i), cat=categories.get(b.getString("category"));
                String labels=b.optString("labels","");
                JSONArray info=new JSONArray();
                List<String> text=new ArrayList<>();
                if(!labels.isEmpty()) for(String key:labels.split(",")){
                    JSONObject t=tags.get(key);
                    info.put(obj("name",t.getString("name"),"emoji",t.getString("emoji")));
                    text.add(t.getString("emoji")+t.getString("name"));
                }
                List<String> fields=new ArrayList<>(Arrays.asList(b.getString("day"),b.getString("kind").equals("income")?"收入":"支出",
                    BigDecimal.valueOf(b.getLong("cents"),2).toPlainString(),cat.getString("name"),String.join("、",text),
                    b.getString("note"),cat.getString("emoji"),info.toString(),b.getString("id"),
                    Long.toString(b.getLong("created_at")),Long.toString(b.getLong("updated_at")),"1"));
                if(pictures!=null){
                    JSONArray names=new JSONArray(b.getString("photos"));
                    for(int j=0;j<names.length();j++) pictures.add(names.getString(j));
                    fields.add(names.toString());
                }
                line(out,fields);
                total++;
            }
            if(rows.length()<300) break;
        }
        out.flush();
        return total;
    }

    private static List<String> next(PushbackReader in) throws IOException {
        ArrayList<String> fields=new ArrayList<>();
        StringBuilder s=new StringBuilder();
        boolean inQuote=false,closed=false;
        for(;;){
            int c=in.read();
            require(s.length()<=2000000&&fields.size()<=HEADER.size(),"CSV 字段过长或列数不符");
            if(c==-1) {
                require(!inQuote,"CSV 末尾不完整");
                if(fields.isEmpty()&&s.length()==0&&!closed) return null;
                fields.add(plain(s.toString()));
                return fields;
            }
            if(inQuote){
                if(c=='"'){
                    int following=in.read();
                    if(following=='"') s.append('"');
                    else { inQuote=false; closed=true; if(following!=-1) in.unread(following); }
                } else s.append((char)c);
            } else if(c==','||c=='\n'||c=='\r'){
                fields.add(plain(s.toString())); s.setLength(0); closed=false;
                if(c=='\r'){
                    int lf=in.read(); if(lf!=-1&&lf!='\n') in.unread(lf);
                }
                if(c!=',') return fields;
            } else if(c=='"'&&!closed&&s.length()==0) inQuote=true;
            else {
                require(!closed&&c!='"',"CSV 引号格式有误");
                s.append((char)c);
            }
        }
    }

    // Scan twice, using a private snapshot so the user confirms exactly what will be merged.
    JSONObject read(Reader input,boolean commit) throws Exception {
        return read(input,commit,null);
    }
    JSONObject read(Reader input,boolean commit,Archive.Restore images) throws Exception {
        PushbackReader in=new PushbackReader(new BufferedReader(input),1);
        int bom=in.read(); if(bom!=-1&&bom!=0xfeff) in.unread(bom);
        List<String> columns=header(images!=null);
        require(columns.equals(next(in)),"表头不匹配，请选择青禾记账导出的 CSV 或完整 ZIP");
        Map<String,String> cats=new HashMap<>(), tags=new HashMap<>();
        for(boolean tag:new boolean[]{false,true}){
            JSONArray a=db.query(tag?"SELECT name,id FROM tags":"SELECT kind,name,id FROM categories");
            for(int i=0;i<a.length();i++){
                JSONObject v=a.getJSONObject(i);
                (tag?tags:cats).put((tag?"":v.getString("kind"))+v.getString("name"),v.getString("id"));
            }
        }
        Set<String> existing=new HashSet<>();
        JSONArray live=db.query("SELECT id FROM bills WHERE deleted_at IS NULL");
        for(int i=0;i<live.length();i++) existing.add(live.getJSONObject(i).getString("id"));
        JSONArray samples=new JSONArray();
        int[] counts={0,0};
        Job scan=()->{
            if(images!=null)images.labels(store,cats,tags,commit);
            for(;;){
                List<String> v;
                int row=counts[0]+counts[1]+1;
                try{v=next(in);}catch(IllegalArgumentException e){throw new IllegalArgumentException("第 "+row+" 条记录，"+e.getMessage());}
                if(v==null)break;
                if(v.size()==1&&v.get(0).isEmpty()) continue;
                try{
                    require(v.size()==columns.size()&&v.get(11).equals("1"),"版本或列数有误");
                    String day=date(v.get(0)),key;
                    try{key=UUID.fromString(v.get(8)).toString();}catch(IllegalArgumentException badId){throw new IllegalArgumentException("账单 ID 有误");}
                    require(key.equals(v.get(8)),"账单 ID 有误");
                    String type=v.get(1).equals("收入")?"income":v.get(1).equals("支出")?"expense":"";
                    long cents=money(v.get(2)), created,updated;
                    try{created=Long.parseLong(v.get(9));updated=Long.parseLong(v.get(10));}
                    catch(NumberFormatException badTime){throw new IllegalArgumentException("创建时间或修改时间格式有误");}
                    kind(type);
                    String name=title(v.get(3)), emoji=icon(v.get(6)), note=v.get(5);
                    require(note.length()<=20000&&created>0&&updated>0,"备注或时间有误");
                    JSONArray info=new JSONArray(v.get(7));
                    if(samples.length()<3)samples.put(obj("day",day,"kind",type,"category",name,"cents",cents));
                    boolean add=existing.add(key);
                    String catKey=type+name;
                    String restored=images==null?null:images.load(new JSONArray(v.get(12)),commit&&add,add);
                    if(add) counts[0]++; else counts[1]++;
                    if(commit&&add){
                        if(!cats.containsKey(catKey)) cats.put(catKey,store.newLabel(false,name,emoji,type,legacy(type,name)));
                        JSONObject old=store.one("SELECT photos FROM bills WHERE id=? AND deleted_at IS NOT NULL",key);
                        if(old!=null) db.execute("DELETE FROM bills WHERE id=?",key);
                        db.execute("INSERT INTO bills VALUES(?,?,?,?,?,?,?,?,?,NULL)",key,type,cents,day,cats.get(catKey),note,
                            restored!=null?restored:old==null?"[]":old.getString("photos"),created,updated);
                    }
                    for(int i=0;i<info.length();i++){
                        JSONObject t=info.getJSONObject(i);
                        String tagName=title(t.getString("name")), tagEmoji=icon(t.getString("emoji"));
                        if(commit&&add){
                            if(!tags.containsKey(tagName)) tags.put(tagName,store.newLabel(true,tagName,tagEmoji,"",false));
                            db.execute("INSERT OR IGNORE INTO relations VALUES(?,?)",key,tags.get(tagName));
                        }
                    }
                } catch(IllegalArgumentException|JSONException ex){
                    String msg=ex.getMessage();
                    throw new IllegalArgumentException("第 "+row+" 条记录，"+(ex instanceof IllegalArgumentException&&msg!=null&&msg.matches(".*[一-龥].*")?msg:"日期、编号、标签或金额格式有误"));
                }
            }
            if(images!=null)images.finish();
        };
        if(commit) db.atomic(scan); else scan.run();
        return obj("added",counts[0],"skipped",counts[1],"samples",samples,
            "newCategories",images==null?0:images.newCategories,"newTags",images==null?0:images.newTags,
            "full",images!=null,"photos",images==null?0:images.total,"newPhotos",images==null?0:images.added);
    }
}
