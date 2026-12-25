package cn.qinghe.ledger;

import java.io.*;
import java.nio.charset.*;
import java.util.*;
import java.util.zip.*;
import org.json.*;
import static cn.qinghe.ledger.Ledger.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** A private snapshot is checked before the merge. Only generated paths are written. */
final class Archive {
    static final String CSV="qinghe-v1/bills.csv", LABELS="qinghe-v1/labels.json", PHOTO_DIR="photos/";
    private static final int JPEG_LIMIT=24<<20, LABEL_LIMIT=8<<20, CSV_LIMIT=256<<20;
    interface Thumbnail { void create(File photo,File thumb) throws IOException; }
    private final Ledger ledger;
    private final File dir;
    private final Thumbnail thumbnail;
    Archive(Ledger ledger,File dir,Thumbnail thumbnail){
        this.ledger=ledger;this.dir=dir;this.thumbnail=thumbnail;
    }
    private static void copy(InputStream in,OutputStream out,int limit) throws IOException{
        byte[] buf=new byte[32768];
        for(int n;(n=in.read(buf))!=-1;){
            limit-=n;
            require(limit>=0,"备份内容超出大小限制");
            if(out!=null)out.write(buf,0,n);
        }
    }
    JSONObject write(OutputStream file) throws Exception {
        Set<String> pictures=new LinkedHashSet<>();
        int count;
        try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(file))){
            ZipEntry data=new ZipEntry(CSV);
            zip.putNextEntry(data);
            count=new Backup(ledger).write(new BufferedWriter(new OutputStreamWriter(zip,UTF_8)),pictures);
            zip.closeEntry();
            require(data.getSize()<=CSV_LIMIT,"账单数据超出完整备份大小限制");
            JSONObject meta=ledger.meta();
            byte[] labels=obj("categories",meta.getJSONArray("categories"),"tags",meta.getJSONArray("tags")).toString().getBytes(UTF_8);
            require(labels.length<=LABEL_LIMIT,"分类和标签数据过大");
            zip.putNextEntry(new ZipEntry(LABELS));
            zip.write(labels);
            zip.closeEntry();
            zip.setLevel(0);
            for(String name:pictures){
                require(name.matches(PHOTO),"附件名称无效");
                File source=new File(dir,name);
                require(source.isFile()&&source.length()>0,"有账单缺少图片，未完成备份，请检查附件");
                zip.putNextEntry(new ZipEntry(PHOTO_DIR+name));
                try(InputStream in=new FileInputStream(source)){copy(in,zip,JPEG_LIMIT);}
                zip.closeEntry();
            }
        }
        return obj("count",count,"photos",pictures.size(),"full",true);
    }
    JSONObject read(File snapshot,boolean commit) throws Exception {
        try(BufferedInputStream in=new BufferedInputStream(new FileInputStream(snapshot))){
            in.mark(2);
            boolean zip=in.read()=='P'&&in.read()=='K';
            in.reset();
            if(!zip)return new Backup(ledger).read(new InputStreamReader(in,UTF_8.newDecoder()),commit);
        }catch(CharacterCodingException e){throw new IllegalArgumentException("文件编码无效，请使用原始 UTF-8 CSV 或 ZIP");}
        List<File> created=new ArrayList<>();
        boolean success=false;
        try(ZipFile zip=new ZipFile(snapshot)){
            Restore restore=new Restore(zip,dir,thumbnail,created);
            JSONObject result;
            try(InputStream in=restore.csv){
                result=new Backup(ledger).read(new InputStreamReader(in,UTF_8.newDecoder()),commit,restore);
            }
            success=true;
            return result;
        }catch(ZipException|EOFException|CharacterCodingException|JSONException e){
            throw new IllegalArgumentException("备份包损坏或格式不完整，请重新选择原始 ZIP");
        }finally{
            if(!success)for(File f:created)f.delete();
        }
    }

    static final class Restore {
        private final ZipFile zip;
        private final File dir;
        private final Thumbnail thumbnail;
        private final List<File> created;
        private final Set<String> remaining=new HashSet<>();
        private final Map<String,String> names=new HashMap<>();
        private final CheckedInputStream csv;
        int total,added,newCategories,newTags;
        Restore(ZipFile zip,File dir,Thumbnail thumbnail,List<File> created) throws IOException {
            this.zip=zip;this.dir=dir;this.thumbnail=thumbnail;this.created=created;
            Enumeration<? extends ZipEntry> entries=zip.entries();
            Set<String> seen=new HashSet<>();
            while(entries.hasMoreElements()){
                ZipEntry entry=entries.nextElement();
                String path=entry.getName();
                require(seen.add(path),"备份包内有重名文件");
                int limit=path.equals(CSV)?CSV_LIMIT:path.equals(LABELS)?LABEL_LIMIT:JPEG_LIMIT;
                require(entry.getSize()>0&&entry.getSize()<=limit,"备份包内有空文件或文件过大");
                if(path.equals(CSV)||path.equals(LABELS))continue;
                require(path.matches(PHOTO_DIR+PHOTO),"备份包包含无法识别的文件");
                remaining.add(path);
            }
            require(seen.contains(CSV)&&seen.contains(LABELS),"缺少账单或分类数据，请使用青禾完整备份");
            csv=open(CSV);
        }
        private CheckedInputStream open(String name) throws IOException {
            ZipEntry entry=zip.getEntry(name);
            require(entry!=null,"备份中的图片缺失");
            // Bound decompression by actual bytes even if the advertised size is wrong.
            InputStream bounded=new FilterInputStream(zip.getInputStream(entry)){
                long left=entry.getSize();
                @Override public int read(byte[] b,int off,int len) throws IOException {
                    int n=super.read(b,off,len);
                    require(n<0?left==0:(left-=n)>=0,"备份包内文件长度不一致");
                    return n;
                }
            };
            return new CheckedInputStream(new BufferedInputStream(bounded),new CRC32());
        }
        private void verify(String path,CheckedInputStream in){
            require(in.getChecksum().getValue()==zip.getEntry(path).getCrc(),"文件校验失败，备份可能已损坏");
        }
        void labels(Ledger l,Map<String,String> cats,Map<String,String> tags,boolean commit) throws Exception {
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            try(CheckedInputStream in=open(LABELS)){
                copy(in,bytes,LABEL_LIMIT);
                verify(LABELS,in);
            }
            JSONObject data=new JSONObject(bytes.toString("UTF-8"));
            for(boolean tag:new boolean[]{false,true}){
                JSONArray a=data.getJSONArray(tag?"tags":"categories");
                Map<String,String> labels=tag?tags:cats;
                for(int i=0;i<a.length();i++){
                    JSONObject item=a.getJSONObject(i);
                    String type=tag?"":kind(item.getString("kind"));
                    String name=title(item.getString("name")),emoji=icon(item.getString("emoji"));
                    if(!labels.containsKey(type+name)){
                        if(tag)newTags++;else newCategories++;
                        labels.put(type+name,commit?l.newLabel(tag,name,emoji,type,item.optInt("historical")==1):"");
                    }
                }
            }
        }
        String load(JSONArray photos,boolean write,boolean add) throws Exception {
            JSONArray result=new JSONArray();
            for(int i=0;i<photos.length();i++){
                String name=photos.getString(i),path=PHOTO_DIR+name;
                require(name.matches(PHOTO),"图片名称无效");
                total++;
                if(add)added++;
                require(zip.getEntry(path)!=null,"备份中的图片缺失");
                boolean first=remaining.remove(path);
                if(first||write&&!names.containsKey(name)){
                    try(CheckedInputStream in=open(path)){
                        if(write){
                            String fresh=id()+".jpg";
                            File target=new File(dir,fresh),thumb=new File(dir,"thumb-"+fresh);
                            created.add(target);created.add(thumb);
                            try(OutputStream out=new FileOutputStream(target)){copy(in,out,JPEG_LIMIT);}
                            verify(path,in);
                            thumbnail.create(target,thumb);
                            names.put(name,fresh);
                        }else{
                            copy(in,null,JPEG_LIMIT);
                            verify(path,in);
                        }
                    }
                }
                if(write)result.put(names.get(name));
            }
            return result.toString();
        }
        void finish(){
            verify(CSV,csv);
            require(remaining.isEmpty(),"备份图片与账单清单不一致");
        }
    }
}
