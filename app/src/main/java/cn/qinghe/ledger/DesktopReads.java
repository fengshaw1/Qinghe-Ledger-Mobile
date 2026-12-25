package cn.qinghe.ledger;
import java.time.LocalDate;
import org.json.*;
import static cn.qinghe.ledger.Ledger.*;

/** Deliberately separate from the local, writable bridge. No path, SQL or file operations. */
final class DesktopReads {
    private final Ledger ledger;
    DesktopReads(Ledger ledger){this.ledger=ledger;}
    JSONObject query(String op,JSONObject p)throws Exception{
        if(op.equals("ledger.meta")){
            JSONObject m=ledger.meta();
            m.remove("last");
            return m;
        }
        require(op.equals("ledger.stats")||op.equals("ledger.bills"),"DENIED");
        String start=date(p.getString("start")),end=date(p.getString("end"));
        long delta=LocalDate.parse(end).toEpochDay()-LocalDate.parse(start).toEpochDay();
        require(delta>=0,"INVALID");
        if(op.equals("ledger.stats")){
            require(delta<=365,"RANGE");
            return ledger.stats(obj("start",start,"end",end));
        }
        int offset=p.optInt("offset",0);
        require(offset>=0&&offset<=10000000,"INVALID");
        JSONArray rows=ledger.db.query("SELECT "+FIELDS+" FROM bills b"+RANGE+ORDER+" LIMIT 31 OFFSET "+offset,start,end);
        boolean more=rows.length()>30;
        if(more)rows.remove(30);
        for(int i=0;i<rows.length();i++){
            JSONObject b=rows.getJSONObject(i);
            String labels=b.optString("labels","");
            b.put("tags",labels.isEmpty()?new JSONArray():new JSONArray(java.util.Arrays.asList(labels.split(","))));
            b.remove("labels");
            b.put("photoCount",new JSONArray(b.getString("photos")).length());
            b.remove("photos");
        }
        return obj("rows",rows,"next",more?offset+30:-1);
    }
}
