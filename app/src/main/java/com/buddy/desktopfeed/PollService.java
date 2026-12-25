package com.buddy.desktopfeed;
import android.app.*;
import android.content.*;
import android.os.*;
import java.io.*; import java.net.*; import java.util.regex.*;
/** Foreground poller: /room/events -> notifications (motion/person). */
public class PollService extends Service {
  static final String CH="room_alerts";
  volatile boolean run=true; Thread th;
  public IBinder onBind(Intent i){ return null; }
  public int onStartCommand(Intent i,int f,int id){
    NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
    nm.createNotificationChannel(new NotificationChannel(CH,"Room alerts",
        NotificationManager.IMPORTANCE_HIGH));
    Notification n=new Notification.Builder(this,CH)
        .setContentTitle("Room alerts on").setContentText("Watching for motion / person")
        .setSmallIcon(android.R.drawable.ic_dialog_alert).build();
    try{ startForeground(41,n); }catch(Exception e){}
    if(th==null||!th.isAlive()){ run=true; th=new Thread(this::loop); th.start(); }
    return START_STICKY;
  }
  void loop(){
    SharedPreferences p=getSharedPreferences("alerts",0);
    long since=p.getLong("since",-1);
    while(run){
      try{
        String base=p.getString("server",""), tok=p.getString("token","");
        if(!base.isEmpty()){
          URL u=new URL(base+"/room/events?since="+Math.max(0,since)+
              "&token="+URLEncoder.encode(tok,"UTF-8"));
          HttpURLConnection c=(HttpURLConnection)u.openConnection();
          c.setConnectTimeout(6000); c.setReadTimeout(6000);
          if(c.getResponseCode()==200){
            String body=readAll(c.getInputStream());
            Matcher lm=Pattern.compile("\"last_event_id\"\\s*:\\s*(\\d+)").matcher(body);
            long last=lm.find()?Long.parseLong(lm.group(1)):since;
            if(since<0){ since=last; } // baseline: don't replay old events
            else{
              Matcher m=Pattern.compile(
                "\"id\"\\s*:\\s*(\\d+),\\s*\"type\"\\s*:\\s*\"([^\"]+)\",\\s*\"detail\"\\s*:\\s*\"([^\"]*)\"")
                .matcher(body);
              while(m.find()){
                long eid=Long.parseLong(m.group(1));
                if(eid>since) notify(eid,m.group(2),m.group(3));
              }
              since=Math.max(since,last);
            }
            p.edit().putLong("since",since).apply();
          }
          c.disconnect();
        }
      }catch(Exception e){}
      try{ Thread.sleep(10000); }catch(Exception e){}
    }
  }
  String readAll(InputStream in) throws Exception{
    ByteArrayOutputStream b=new ByteArrayOutputStream(); byte[] buf=new byte[8192]; int n;
    while((n=in.read(buf))!=-1) b.write(buf,0,n);
    return b.toString("UTF-8");
  }
  void notify(long id,String type,String detail){
    String title=type.equals("person_entered")?"Person in room":
        type.equals("motion")?"Motion detected":
        type.equals("room_empty")?"Room empty":"Room alert";
    Intent open=new Intent(this,MainActivity.class);
    PendingIntent pi=PendingIntent.getActivity(this,0,open,
        PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    Notification n=new Notification.Builder(this,CH)
        .setContentTitle(title).setContentText(detail)
        .setSmallIcon(android.R.drawable.ic_dialog_alert)
        .setContentIntent(pi).setAutoCancel(true).build();
    ((NotificationManager)getSystemService(NOTIFICATION_SERVICE))
        .notify((int)(1000+(id%100000)),n);
  }
  public void onDestroy(){ run=false; super.onDestroy(); }
}
