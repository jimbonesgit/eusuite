// A stand-in for Android on this computer: Store and SignalStore over a real SQLite in memory (SignalRecordTest).
package android.content;
import java.util.*;
public class ContentValues { public final LinkedHashMap<String,Object> m=new LinkedHashMap<>();
 public void put(String k,String v){m.put(k,v);} public void put(String k,Integer v){m.put(k,v);} public void put(String k,Long v){m.put(k,v);}
 public void put(String k,byte[] v){m.put(k,v);} public void put(String k,Boolean v){m.put(k,v);} public void put(String k,Double v){m.put(k,v);} public void put(String k,Float v){m.put(k,v);}
 public void putNull(String k){m.put(k,null);} public int size(){return m.size();} }
