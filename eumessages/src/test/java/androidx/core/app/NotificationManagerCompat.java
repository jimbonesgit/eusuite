// A stand-in for Android on this computer: Store and SignalStore over a real SQLite in memory (SignalRecordTest).
package androidx.core.app;
public final class NotificationManagerCompat { public static NotificationManagerCompat from(android.content.Context c){return new NotificationManagerCompat();} public boolean areNotificationsEnabled(){return false;} public void cancel(int i){} public void cancel(String t,int i){} }
