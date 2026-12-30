// A stand-in for Android on this computer: Store and SignalStore over a real SQLite in memory (SignalRecordTest).
package android.database.sqlite;
import android.content.Context;
public abstract class SQLiteOpenHelper { SQLiteDatabase d;
 public SQLiteOpenHelper(Context c,String n,SQLiteDatabase.CursorFactory f,int v){}
 public synchronized SQLiteDatabase getWritableDatabase(){ if(d==null){d=new SQLiteDatabase(); onCreate(d);} return d; } public SQLiteDatabase getReadableDatabase(){return getWritableDatabase();}
 public abstract void onCreate(SQLiteDatabase d); public abstract void onUpgrade(SQLiteDatabase d,int a,int b); public void onOpen(SQLiteDatabase d){} public void onConfigure(SQLiteDatabase d){} public void close(){} }
