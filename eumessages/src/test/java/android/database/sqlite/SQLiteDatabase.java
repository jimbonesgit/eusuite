// A stand-in for Android on this computer: Store and SignalStore over a real SQLite in memory (SignalRecordTest).
package android.database.sqlite;
import android.content.ContentValues; import android.database.Cursor; import java.sql.*; import java.util.*;
public class SQLiteDatabase { public interface CursorFactory{} public static final int CONFLICT_REPLACE=5; final Connection c; int depth; boolean ok;
 public SQLiteDatabase(){ try{ c=DriverManager.getConnection("jdbc:sqlite::memory:"); }catch(SQLException e){throw new RuntimeException(e);} }
 PreparedStatement p(String q,Object[] a)throws SQLException{ PreparedStatement s=c.prepareStatement(q); if(a!=null)for(int i=0;i<a.length;i++) s.setObject(i+1,a[i]); return s; }
 int up(String q,Object[] a){ try(PreparedStatement s=p(q,a)){ s.execute(); return s.getUpdateCount(); }catch(SQLException e){throw new RuntimeException(q,e);} }
 public void execSQL(String q){up(q,null);} public void execSQL(String q,Object[] a){up(q,a);}
 public Cursor rawQuery(String q,String[] a){ List<Object[]> rows=new ArrayList<>(); 
  // Android binds every selection argument as text; columns keep their affinity
  try(PreparedStatement s=p(q,a); ResultSet r=s.executeQuery()){ int n=r.getMetaData().getColumnCount(); while(r.next()){Object[] o=new Object[n]; for(int i=0;i<n;i++)o[i]=r.getObject(i+1); rows.add(o);} }catch(SQLException e){throw new RuntimeException(q,e);} 
  int[] at={-1};
  return (Cursor)java.lang.reflect.Proxy.newProxyInstance(SQLiteDatabase.class.getClassLoader(),new Class<?>[]{Cursor.class},(px,m,x)->{ switch(m.getName()){
   case "moveToNext": return ++at[0]<rows.size(); case "moveToFirst": at[0]=0; return rows.size()>0; case "getCount": return rows.size(); case "close": return null;
   case "isNull": return rows.get(at[0])[(int)x[0]]==null;
   case "getString": {Object v=rows.get(at[0])[(int)x[0]]; return v==null?null:v.toString();}
   case "getLong": {Object v=rows.get(at[0])[(int)x[0]]; return v==null?0L:v instanceof Number?((Number)v).longValue():Long.parseLong(v.toString());}
   case "getInt": {Object v=rows.get(at[0])[(int)x[0]]; return v==null?0:v instanceof Number?((Number)v).intValue():Integer.parseInt(v.toString());}
   case "getBlob": return (byte[])rows.get(at[0])[(int)x[0]];
   default: throw new UnsupportedOperationException(m.getName()); }}); }
 long ins(String w,String t,ContentValues v){ String k=String.join(",",v.m.keySet()); String q=String.join(",",Collections.nCopies(v.m.size(),"?")); up(w+" INTO "+t+"("+k+") VALUES("+q+")",v.m.values().toArray());
  try(Statement s=c.createStatement(); ResultSet r=s.executeQuery("SELECT last_insert_rowid()")){r.next();return r.getLong(1);}catch(SQLException e){throw new RuntimeException(e);} }
 public long insert(String t,String n,ContentValues v){return ins("INSERT",t,v);} public long insertWithOnConflict(String t,String n,ContentValues v,int f){return ins("INSERT OR REPLACE",t,v);}
 public int update(String t,ContentValues v,String w,String[] a){ List<Object> x=new ArrayList<>(v.m.values()); if(a!=null)x.addAll(Arrays.asList(a)); StringBuilder b=new StringBuilder(); for(String k:v.m.keySet())b.append(b.length()>0?",":"").append(k).append("=?"); return up("UPDATE "+t+" SET "+b+(w==null?"":" WHERE "+w),x.toArray()); }
 public int delete(String t,String w,String[] a){return up("DELETE FROM "+t+(w==null?"":" WHERE "+w),a);}
 void x(String s){up(s,null);} public void beginTransaction(){ if(depth++==0){ok=false;x("BEGIN");} } public void setTransactionSuccessful(){ok=true;} public void endTransaction(){ if(--depth==0)x(ok?"COMMIT":"ROLLBACK"); } }
