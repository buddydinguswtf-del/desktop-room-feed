package com.buddy.desktopfeed;
import android.app.Activity; import android.content.*;
import android.graphics.*; import android.net.Uri; import android.os.*;
import android.provider.MediaStore; import android.view.*; import android.widget.*;
import java.io.*; import java.net.*; import java.util.*;
public class MainActivity extends Activity {
  ImageView img; TextView status; EditText server, token, typeBox;
  Button startBtn, deskBtn, roomBtn; Switch remoteSw, notifySw; SeekBar sensBar; EditText cooldownBox; TextView sensLbl; String feed="desktop"; LinearLayout remoteBar;
  volatile boolean running=false; Thread th; Bitmap last;
  String DEF_SERVER="http://100.x.x.x:8898";
  String DEF_TOKEN="CHANGE_ME";
  protected void onCreate(Bundle b){ super.onCreate(b);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
    root.setBackgroundColor(Color.BLACK);
    LinearLayout bar=new LinearLayout(this); bar.setOrientation(LinearLayout.HORIZONTAL);
    SharedPreferences p=getPreferences(0);
    server=new EditText(this); server.setText(p.getString("server",DEF_SERVER));
    server.setTextColor(Color.WHITE); server.setHint("Server"); server.setSingleLine(true);
    token=new EditText(this); token.setText(p.getString("token",DEF_TOKEN));
    token.setTextColor(Color.WHITE); token.setHint("Token"); token.setSingleLine(true);
    deskBtn=new Button(this); deskBtn.setText("Desktop"); roomBtn=new Button(this); roomBtn.setText("Room"); startBtn=new Button(this); startBtn.setText("Start");
    Button snap=new Button(this); snap.setText("Snapshot");
    remoteSw=new Switch(this); remoteSw.setText("Remote"); remoteSw.setTextColor(Color.WHITE);
    remoteSw.setChecked(false);
    status=new TextView(this); status.setText("Tailscale ON, then Start. Remote OFF by default.");
    status.setTextColor(Color.YELLOW); status.setPadding(12,8,12,8);
    bar.addView(server,new LinearLayout.LayoutParams(0,-2,3));
    bar.addView(token,new LinearLayout.LayoutParams(0,-2,2));
    bar.addView(deskBtn); bar.addView(roomBtn); bar.addView(startBtn); bar.addView(snap); bar.addView(remoteSw);
    remoteBar=new LinearLayout(this); remoteBar.setOrientation(LinearLayout.HORIZONTAL);
    remoteBar.setVisibility(View.GONE);
    typeBox=new EditText(this); typeBox.setHint("Type to PC...");
    typeBox.setTextColor(Color.WHITE); typeBox.setSingleLine(true);
    Button send=new Button(this); send.setText("Send");
    Button enter=new Button(this); enter.setText("Enter");
    Button esc=new Button(this); esc.setText("Esc");
    Button bksp=new Button(this); bksp.setText("Bksp");
    Button rclick=new Button(this); rclick.setText("Right-click mode");
    remoteBar.addView(typeBox,new LinearLayout.LayoutParams(0,-2,1));
    remoteBar.addView(send); remoteBar.addView(enter); remoteBar.addView(esc);
    remoteBar.addView(bksp); remoteBar.addView(rclick);
    img=new ImageView(this); img.setScaleType(ImageView.ScaleType.FIT_CENTER);
    img.setBackgroundColor(Color.DKGRAY);
    LinearLayout alertBar=new LinearLayout(this); alertBar.setOrientation(LinearLayout.HORIZONTAL);
    notifySw=new Switch(this); notifySw.setText("Alerts"); notifySw.setTextColor(Color.WHITE);
    sensLbl=new TextView(this); sensLbl.setTextColor(Color.WHITE);
    sensBar=new SeekBar(this); sensBar.setMax(99);
    SharedPreferences ap=getSharedPreferences("alerts",0);
    int sens0=ap.getInt("sensitivity",50); sensBar.setProgress(sens0-1);
    sensLbl.setText("Sens "+sens0);
    sensBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
      public void onProgressChanged(SeekBar b,int v,boolean u){ sensLbl.setText("Sens "+(v+1)); }
      public void onStartTrackingTouch(SeekBar b){} public void onStopTrackingTouch(SeekBar b){} });
    cooldownBox=new EditText(this); cooldownBox.setSingleLine(true);
    cooldownBox.setTextColor(Color.WHITE); cooldownBox.setHint("Cooldown s");
    cooldownBox.setText(""+ap.getInt("cooldown",60));
    Button applyBtn=new Button(this); applyBtn.setText("Apply alerts");
    alertBar.addView(notifySw); alertBar.addView(sensLbl);
    alertBar.addView(sensBar,new LinearLayout.LayoutParams(0,-2,1));
    alertBar.addView(cooldownBox); alertBar.addView(applyBtn);
    root.addView(bar); root.addView(remoteBar); root.addView(alertBar); root.addView(status);
    notifySw.setChecked(ap.getBoolean("notify",false));
    applyBtn.setOnClickListener(v->applyAlerts());
    notifySw.setOnCheckedChangeListener((v,on)->{ if(on) applyAlerts(); else stopAlerts(); });
    root.addView(img,new LinearLayout.LayoutParams(-1,0,1));
    setContentView(root);
    deskBtn.setOnClickListener(v->{feed="desktop";status.setText("Desktop feed");if(running){stop();start();}});
    roomBtn.setOnClickListener(v->{feed="room";status.setText("Room feed");if(running){stop();start();}});
    startBtn.setOnClickListener(v->{ if(running) stop(); else start(); });
    snap.setOnClickListener(v->saveSnap());
    remoteSw.setOnCheckedChangeListener((v,on)->{
      remoteBar.setVisibility(on?View.VISIBLE:View.GONE);
      post("/remote","{\"enabled\":"+on+"}",
        r->status.setText(on?"Remote ON: tap screen to click":"Remote OFF")); });
    final boolean[] rightMode={false};
    rclick.setOnClickListener(v->{ rightMode[0]=!rightMode[0];
      rclick.setText(rightMode[0]?"Right-click ON":"Right-click mode"); });
    img.setOnTouchListener((v,e)->{
      if(!remoteSw.isChecked()||last==null) return false;
      if(e.getAction()!=MotionEvent.ACTION_DOWN) return true;
      float vw=v.getWidth(), vh=v.getHeight();
      float scale=Math.min(vw/last.getWidth(), vh/last.getHeight());
      float dw=last.getWidth()*scale, dh=last.getHeight()*scale;
      float x=(e.getX()-(vw-dw)/2)/dw, y=(e.getY()-(vh-dh)/2)/dh;
      if(x<0||x>1||y<0||y>1) return true;
      post("/input",String.format(Locale.US,
        "{\"type\":\"click\",\"x\":%.4f,\"y\":%.4f,\"button\":\"%s\"}",
        x,y,rightMode[0]?"right":"left"),null);
      return true; });
    send.setOnClickListener(v->{ String t=typeBox.getText().toString();
      post("/input","{\"type\":\"text\",\"text\":\""+jsonEsc(t)+"\"}",null);
      typeBox.setText(""); });
    enter.setOnClickListener(v->post("/input","{\"type\":\"key\",\"key\":\"enter\"}",null));
    esc.setOnClickListener(v->post("/input","{\"type\":\"key\",\"key\":\"esc\"}",null));
    bksp.setOnClickListener(v->post("/input","{\"type\":\"key\",\"key\":\"backspace\"}",null));
  }
  void applyAlerts(){
    if(android.os.Build.VERSION.SDK_INT>=33)
      requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},7);
    int sens=sensBar.getProgress()+1; int cd=60;
    try{ cd=Math.max(0,Integer.parseInt(cooldownBox.getText().toString().trim())); }catch(Exception e){} final int cdf=cd;
    getPreferences(0).edit().putString("server",base())
      .putString("token",token.getText().toString().trim()).apply();
    getSharedPreferences("alerts",0).edit().putBoolean("notify",notifySw.isChecked())
      .putInt("sensitivity",sens).putInt("cooldown",cd)
      .putString("server",base()).putString("token",token.getText().toString().trim()).apply();
    post("/room/settings","{\"motion_enabled\":true,\"notify_motion\":true,\"notify_person\":true,\"sensitivity\":"+sens+",\"cooldown_seconds\":"+cd+"}",
      r->status.setText("Alerts settings saved (sens "+sens+", cooldown "+cdf+"s)"));
    if(notifySw.isChecked()){
      Intent i=new Intent(this,PollService.class);
      if(android.os.Build.VERSION.SDK_INT>=26) startForegroundService(i); else startService(i);
      status.setText("Room alerts ON - polling every 10s");
    }
  }
  void stopAlerts(){
    getSharedPreferences("alerts",0).edit().putBoolean("notify",false).apply();
    stopService(new Intent(this,PollService.class));
    status.setText("Room alerts OFF");
  }
  String jsonEsc(String s){ return s.replace("\\","\\\\").replace("\"","\\\"")
      .replace("\n","\\n"); }
  interface Cb{ void run(String r); }
  void post(String path,String json,Cb cb){ new Thread(()->{
    try{ URL u=new URL(base()+path+"?token="+
        URLEncoder.encode(token.getText().toString().trim(),"UTF-8"));
      HttpURLConnection c=(HttpURLConnection)u.openConnection();
      c.setRequestMethod("POST"); c.setDoOutput(true);
      c.setRequestProperty("Content-Type","application/json");
      c.setConnectTimeout(5000); c.setReadTimeout(5000);
      c.getOutputStream().write(json.getBytes("UTF-8"));
      int code=c.getResponseCode();
      if(cb!=null) runOnUiThread(()->cb.run(""+code));
      else if(code!=200) runOnUiThread(()->
        status.setText("Input HTTP "+code+" (remote on? Tailscale?)"));
    }catch(Exception e){ runOnUiThread(()->
      status.setText("Input error: "+e.getMessage())); } }).start(); }
  String base(){ String s=server.getText().toString().trim();
    while(s.endsWith("/")) s=s.substring(0,s.length()-1); return s; }
  void start(){ getPreferences(0).edit().putString("server",base())
      .putString("token",token.getText().toString().trim()).apply();
    running=true; startBtn.setText("Stop"); status.setText("Connecting...");
    th=new Thread(this::stream); th.start(); }
  void stop(){ running=false; startBtn.setText("Start"); status.setText("Stopped"); }
  void stream(){
    try{
      URL u=new URL(base()+"/"+feed+"/stream.mjpg?token="+
        URLEncoder.encode(token.getText().toString().trim(),"UTF-8"));
      HttpURLConnection c=(HttpURLConnection)u.openConnection();
      c.setConnectTimeout(8000); c.setReadTimeout(15000);
      if(c.getResponseCode()!=200) throw new IOException("HTTP "+c.getResponseCode());
      InputStream in=new BufferedInputStream(c.getInputStream());
      ByteArrayOutputStream buf=new ByteArrayOutputStream();
      int prev=-1, cur, frames=0; boolean inJpeg=false;
      while(running && (cur=in.read())!=-1){
        if(!inJpeg){ if(prev==0xFF && cur==0xD8){ inJpeg=true; buf.reset();
            buf.write(0xFF); buf.write(0xD8); } }
        else { buf.write(cur);
          if(prev==0xFF && cur==0xD9){ inJpeg=false;
            byte[] jpg=buf.toByteArray();
            Bitmap bm=BitmapFactory.decodeByteArray(jpg,0,jpg.length);
            if(bm!=null){ last=bm; frames++; int f=frames;
              runOnUiThread(()->{ img.setImageBitmap(bm);
                if(!remoteSw.isChecked()) status.setText(feed+" live - frame "+f); }); } } }
        prev=cur;
      }
      c.disconnect();
    }catch(Exception e){ if(running) runOnUiThread(()->
      status.setText("Error: "+e.getMessage()+" (Tailscale on?)")); }
    runOnUiThread(()->{ if(running){running=false; startBtn.setText("Start");} });
  }
  void saveSnap(){ if(last==null){ status.setText("No frame yet"); return; }
    try{ ContentValues v=new ContentValues();
      v.put(MediaStore.Images.Media.DISPLAY_NAME,feed+"_"+System.currentTimeMillis()+".jpg");
      v.put(MediaStore.Images.Media.MIME_TYPE,"image/jpeg");
      v.put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/DesktopFeed");
      Uri uri=getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,v);
      OutputStream o=getContentResolver().openOutputStream(uri);
      last.compress(Bitmap.CompressFormat.JPEG,92,o); o.close();
      status.setText("Saved to Pictures/DesktopFeed");
    }catch(Exception e){ status.setText("Save failed: "+e.getMessage()); } }
  protected void onDestroy(){ running=false; super.onDestroy(); }
}
