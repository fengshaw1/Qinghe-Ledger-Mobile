package cn.qinghe.ledger;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import org.json.*;
import static cn.qinghe.ledger.Ledger.*;
import static cn.qinghe.ledger.Check.*;

final class RestoreChecks {
    static void jpeg(File picture)throws IOException {
        BufferedImage image=new BufferedImage(180,200,BufferedImage.TYPE_INT_RGB);
        for(int y=0;y<200;y++)for(int x=0;x<180;x++)image.setRGB(x,y,(y<<16)+(x<<8)+64);
        ImageIO.write(image,"jpg",picture);
    }
    static void thumb(File from,File to)throws IOException {
        BufferedImage image=ImageIO.read(from);
        require(image!=null,"图片解码失败");
        ImageIO.write(image.getSubimage(0,0,168,168),"jpg",to);
    }
    static void migrate()throws Exception {
        TestDb db=new TestDb();
        Ledger l=new Ledger(db);
        db.execute("CREATE TABLE categories(id TEXT PRIMARY KEY,name TEXT NOT NULL UNIQUE,emoji TEXT NOT NULL,sort_order INTEGER,is_default INTEGER)");
        db.execute("CREATE TABLE bills(id TEXT PRIMARY KEY,kind TEXT,cents INTEGER,day TEXT,category TEXT REFERENCES categories(id),note TEXT,photos TEXT,created_at INTEGER,updated_at INTEGER,deleted_at INTEGER)");
        db.execute("CREATE TABLE tags(id TEXT PRIMARY KEY,name TEXT,emoji TEXT,color TEXT)");
        db.execute("CREATE TABLE relations(bill TEXT REFERENCES bills(id) ON DELETE CASCADE,tag TEXT REFERENCES tags(id) ON DELETE CASCADE,PRIMARY KEY(bill,tag))");
        db.execute("CREATE TABLE exports(id TEXT PRIMARY KEY,exported_at INTEGER,file_path TEXT,include_images INTEGER)");
        db.execute("INSERT INTO exports VALUES('x',123,'old',0)");
        db.execute("CREATE INDEX bill_dates ON bills(day)");
        String tag=id(),photo=id()+".jpg";
        db.execute("INSERT INTO tags VALUES(?,'通勤','',NULL)",tag);
        List<String> ids=new ArrayList<>();
        for(String name:new String[]{"其他","交通","稿费","工资"}){
            String cat=id();
            db.execute("INSERT INTO categories VALUES(?,?,?,0,0)",cat,name,"🌿");
            for(String kind:new String[]{"income","expense"}){
                String bill=id();
                ids.add(bill);
                db.execute("INSERT INTO bills VALUES(?,?,1234,'2026-12-21',?,'备注',?,1,2,NULL)",bill,kind,cat,new JSONArray().put(photo).toString());
                db.execute("INSERT INTO relations VALUES(?,?)",bill,tag);
            }
        }
        db.execute("UPDATE bills SET deleted_at=3 WHERE id=?",ids.get(6));
        db.atomic(l::upgradeV1);
        check(l.meta().getInt("count")==7&&l.meta().getLong("last")==0);
        check(db.query("PRAGMA foreign_key_check").length()==0);
        check(db.query("SELECT * FROM relations").length()==8);
        check(db.query("SELECT * FROM bills WHERE deleted_at=3").length()==1);
        check(db.query("SELECT * FROM bills WHERE photos LIKE ? AND updated_at=2 AND cents=1234","%"+photo+"%").length()==8);
        check(db.query("SELECT * FROM categories WHERE kind='income' AND name='交通' AND historical=1").length()==1);
        check(db.query("SELECT * FROM categories WHERE kind='income' AND name='稿费' AND historical=0").length()==1);
        check(!category(l,"income","其他").equals(category(l,"expense","其他")));
        check(db.query("SELECT * FROM bills b JOIN categories c ON b.category=c.id AND c.kind=b.kind").length()==8);
        System.out.println("PASS upgrade 1.0.2: separate kinds, custom labels, legacy categories, soft deletes, photos, timestamps and foreign keys");
    }
    static void run()throws Exception {
        migrate();
        File dir=Files.createTempDirectory(Paths.get(".cache"),"restore-").toFile();
        File source=new File(dir,"source"),target=new File(dir,"restore"),file=new File(dir,"backup.zip");
        source.mkdir();target.mkdir();
        Ledger l=fresh();
        String note="账单,测试\n第二行 \"🍃\"";
        String tag=l.newLabel(true,"稿件","📚","",false);
        String picture=id()+".jpg",second=id()+".jpg";
        jpeg(new File(source,picture));jpeg(new File(source,second));
        byte[] original=Files.readAllBytes(new File(source,picture).toPath());
        String key="";
        for(String kind:new String[]{"income","expense"}){
            String cat=l.newLabel(false,"项目","🌿",kind,false);
            String bill=l.save(obj("amount","6381.25","day","2026-12-12","kind",kind,"category",cat,"note",note,
                "photos",kind.equals("income")?new JSONArray().put(picture).put(second):new JSONArray(),"tags",new JSONArray().put(tag)));
            if(kind.equals("income"))key=bill;
        }
        l.newLabel(false,"闲置出售","🔖","income",false);
        try(OutputStream out=new FileOutputStream(file)){
            JSONObject written=new Archive(l,source,RestoreChecks::thumb).write(out);
            check(written.getInt("count")==2&&written.getInt("photos")==2);
        }
        File csv=new File(dir,"plain.csv");
        try(Writer w=Files.newBufferedWriter(csv.toPath())){check(new Backup(l).write(w)==2);}
        Ledger plain=fresh();
        Archive csvImport=new Archive(plain,target,RestoreChecks::thumb);
        check(csvImport.read(csv,false).getInt("added")==2&&plain.meta().getInt("count")==0);
        check(!csvImport.read(csv,true).getBoolean("full"));
        check(plain.one("SELECT photos FROM bills WHERE id=?",key).getString("photos").equals("[]"));
        check(plain.db.query("SELECT * FROM categories WHERE name='项目'").length()==2);
        check(plain.one("SELECT day,note,cents FROM bills WHERE id=?",key).getString("note").equals(note));
        Files.writeString(csv.toPath(),"bad,row\n",StandardOpenOption.APPEND);
        try{csvImport.read(csv,false);throw new AssertionError();}catch(IllegalArgumentException good){check(good.getMessage().contains("第 3 条"));}
        // Close the old database and remove only these two generated fixtures.
        ((TestDb)l.db).conn.close();
        Files.delete(new File(source,picture).toPath());
        Files.delete(new File(source,second).toPath());
        Ledger clean=fresh();
        Archive restore=new Archive(clean,target,RestoreChecks::thumb);
        JSONObject preview=restore.read(file,false);
        check(preview.getInt("newCategories")==3&&preview.getInt("newTags")==1);
        check(preview.getInt("newPhotos")==2&&preview.getInt("added")==2);
        check(clean.meta().getInt("count")==0&&target.list().length==0);
        int[] calls={0};
        try{
            new Archive(clean,target,(a,b)->{if(++calls[0]==2)throw new IOException();thumb(a,b);}).read(file,true);
            throw new AssertionError();
        }catch(IOException expected){}
        check(calls[0]==2&&target.list().length==0&&clean.meta().getInt("count")==0&&clean.meta().getJSONArray("categories").length()==16);
        JSONObject report=restore.read(file,true);
        check(report.getInt("added")==2&&report.getInt("newPhotos")==2&&target.list().length==4);
        check(restore.read(file,true).getInt("skipped")==2&&target.list().length==4);
        JSONObject r=clean.one("SELECT b.*,c.name FROM bills b JOIN categories c ON b.category=c.id WHERE b.id=?",key);
        check(r.getString("day").equals("2026-12-12")&&r.getString("note").equals(note)&&r.getLong("cents")==638125);
        check(r.getString("name").equals("项目")&&r.getString("kind").equals("income"));
        check(clean.db.query("SELECT * FROM relations").length()==2);
        check(!category(clean,"income","项目").equals(category(clean,"expense","项目")));
        check(category(clean,"income","闲置出售")!=null);
        JSONArray files=new JSONArray(r.getString("photos"));
        check(files.length()==2);
        for(int i=0;i<2;i++){
            String name=files.getString(i);
            check(!name.equals(picture)&&Arrays.equals(original,Files.readAllBytes(new File(target,name).toPath())));
            check(ImageIO.read(new File(target,"thumb-"+name)).getWidth()==168);
        }
        File missing=new File(dir,"missing.zip");
        try(ZipFile zip=new ZipFile(file);ZipOutputStream out=new ZipOutputStream(new FileOutputStream(missing))){
            for(String name:new String[]{Archive.CSV,Archive.LABELS}){
                out.putNextEntry(new ZipEntry(name));
                try(InputStream in=zip.getInputStream(zip.getEntry(name))){in.transferTo(out);}
                out.closeEntry();
            }
        }
        try{restore.read(missing,false);throw new AssertionError();}catch(IllegalArgumentException good){check(good.getMessage().contains("图片"));}
        check(clean.meta().getInt("count")==2);
        Ledger empty=fresh();
        empty.newLabel(false,"独立摄影","📸","income",false);
        try(OutputStream out=new FileOutputStream(file)){new Archive(empty,source,RestoreChecks::thumb).write(out);}
        check(restore.read(file,false).getInt("newCategories")==1);
        check(restore.read(file,true).getInt("added")==0);
        check(category(clean,"income","独立摄影")!=null);
        System.out.println("PASS file detection, CSV fields, bad row details, empty category-only archive");
        System.out.println("PASS ZIP 2 photos: fresh database, preview, byte equality, thumbnails, amount, note, date, type, tags, unused categories, duplicate, missing files, transaction and file rollback");
    }
}
