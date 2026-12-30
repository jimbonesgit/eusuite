// A stand-in for Android on this computer: Store and SignalStore over a real SQLite in memory (SignalRecordTest).
package android.content;
import java.lang.reflect.*; import java.util.*;
public class Context { public static final int MODE_PRIVATE=0; final Map<String,Object> pr=new HashMap<>(); final java.io.File f;
 public Context(){ try{f=java.nio.file.Files.createTempDirectory("ctx").toFile();}catch(Exception e){throw new RuntimeException(e);} }
 public Context getApplicationContext(){return this;} public java.io.File getFilesDir(){return f;} public String getPackageName(){return "com.eumeter.eumessages";}
 public Object getSystemService(String s){return null;} public int checkPermission(String a,int b,int c){return -1;}
 public android.content.pm.PackageManager getPackageManager(){return null;} public ContentResolver getContentResolver(){return null;}
 public android.content.pm.ApplicationInfo getApplicationInfo(){return new android.content.pm.ApplicationInfo();}
 public SharedPreferences getSharedPreferences(String n,int m){ return (SharedPreferences)Proxy.newProxyInstance(Context.class.getClassLoader(),new Class<?>[]{SharedPreferences.class},(p,me,a)->{
  if(me.getName().startsWith("get")){ Object v=pr.get(a[0]); return v!=null?v:a[1]; } if(me.getName().equals("contains"))return pr.containsKey(a[0]);
  if(me.getName().equals("edit")){ return Proxy.newProxyInstance(Context.class.getClassLoader(),new Class<?>[]{SharedPreferences.Editor.class},(e,x,b)->{ if(x.getName().startsWith("put")){pr.put((String)b[0],b[1]);return e;} if(x.getName().equals("remove")){pr.remove(b[0]);return e;} if(x.getName().equals("commit"))return true; return x.getReturnType()==void.class?null:e;}); } return null; }); } }
