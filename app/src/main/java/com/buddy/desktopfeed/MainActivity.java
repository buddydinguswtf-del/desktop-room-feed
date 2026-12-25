package com.buddy.desktopfeed;
import android.app.Activity; import android.content.*;
import android.graphics.*; import android.net.Uri; import android.os.*;
import android.provider.MediaStore; import android.view.*; import android.widget.*;
import java.io.*; import java.net.*; import java.util.*;
import android.media.*;
import android.util.Base64;
public class MainActivity extends Activity {
  ZoomView img; TextView status; EditText server, token, typeBox;
  Button startBtn, deskBtn, roomBtn; Switch remoteSw, notifySw; SeekBar sensBar; EditText cooldownBox; TextView sensLbl; String feed="desktop"; LinearLayout remoteBar;
  volatile boolean running=false; Thread th; Bitmap last;
  Switch soundSw; Button muteBtn; SeekBar volBar; volatile boolean soundOn=false, muted=false;
  volatile float volume=1f; Thread audioTh; volatile Socket audioSock;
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
    img=new ZoomView(this);
    Button zin=new Button(this); zin.setText("+"); Button zout=new Button(this); zout.setText("-");
    Button zreset=new Button(this); zreset.setText("1x");
    zin.setOnClickListener(v->{img.zoomBy(1.4f);status.setText("Zoom "+String.format(Locale.US,"%.1f",img.getZoom())+"x - drag to pan, double-tap resets");});
    zout.setOnClickListener(v->{img.zoomBy(1/1.4f);status.setText("Zoom "+String.format(Locale.US,"%.1f",img.getZoom())+"x");});
    zreset.setOnClickListener(v->{img.resetZoom();status.setText("Zoom reset 1x");});
    bar.addView(zin); bar.addView(zout); bar.addView(zreset);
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
    LinearLayout audioBar=new LinearLayout(this); audioBar.setOrientation(LinearLayout.HORIZONTAL);
    soundSw=new Switch(this); soundSw.setText("Sound"); soundSw.setTextColor(Color.WHITE);
    muteBtn=new Button(this); muteBtn.setText("Mute");
    TextView volLbl=new TextView(this); volLbl.setText(" Vol "); volLbl.setTextColor(Color.WHITE);
    volBar=new SeekBar(this); volBar.setMax(200); volBar.setProgress(100);
    audioBar.addView(soundSw); audioBar.addView(muteBtn); audioBar.addView(volLbl);
    audioBar.addView(volBar,new LinearLayout.LayoutParams(0,-2,1));
    soundSw.setOnCheckedChangeListener((v,on)->{ soundOn=on; if(on) startAudio(); else stopAudio(); });
    muteBtn.setOnClickListener(v->{ muted=!muted; muteBtn.setText(muted?"Unmute":"Mute"); });
    volBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
      public void onProgressChanged(SeekBar b,int v,boolean u){ volume=v/100f; }
      public void onStartTrackingTouch(SeekBar b){} public void onStopTrackingTouch(SeekBar b){} });
    root.addView(bar); root.addView(remoteBar); root.addView(alertBar); root.addView(audioBar); root.addView(status);
    notifySw.setChecked(ap.getBoolean("notify",false));
    applyBtn.setOnClickListener(v->applyAlerts());
    notifySw.setOnCheckedChangeListener((v,on)->{ if(on) applyAlerts(); else stopAlerts(); });
    root.addView(img,new LinearLayout.LayoutParams(-1,0,1));
    setContentView(root);
    deskBtn.setOnClickListener(v->{img.resetZoom();feed="desktop";status.setText("Desktop feed");if(running){stop();start();} if(soundOn){stopAudio();startAudio();}});
    roomBtn.setOnClickListener(v->{img.resetZoom();feed="room";status.setText("Room feed");if(running){stop();start();} if(soundOn){stopAudio();startAudio();}});
    startBtn.setOnClickListener(v->{ if(running) stop(); else start(); });
    snap.setOnClickListener(v->saveSnap());
    remoteSw.setOnCheckedChangeListener((v,on)->{
      remoteBar.setVisibility(on?View.VISIBLE:View.GONE);
      post("/remote","{\"enabled\":"+on+"}",
        r->status.setText(on?"Remote ON: tap screen to click":"Remote OFF")); });
    final boolean[] rightMode={false};
    rclick.setOnClickListener(v->{ rightMode[0]=!rightMode[0];
      rclick.setText(rightMode[0]?"Right-click ON":"Right-click mode"); });
    img.setTapListener((fx,fy)->{
      if(!remoteSw.isChecked()||last==null||img.getZoom()>1.01f) return;
      post("/input",String.format(Locale.US,
        "{\"type\":\"click\",\"x\":%.4f,\"y\":%.4f,\"button\":\"%s\"}",
        fx,fy,rightMode[0]?"right":"left"),null); });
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
  protected void onDestroy(){ running=false; soundOn=false; stopAudio(); super.onDestroy(); }
  void stopAudio(){ try{ if(audioSock!=null) audioSock.close(); }catch(Exception e){} audioSock=null; }
  void startAudio(){ final String f=feed; audioTh=new Thread(()->audioLoop(f)); audioTh.start(); }
  void audioLoop(String f){
    AudioTrack track=null;
    try{
      URI uri=new URI(base()); String host=uri.getHost(); int port=uri.getPort()>0?uri.getPort():80;
      Socket sock=new Socket(); audioSock=sock;
      sock.connect(new InetSocketAddress(host,port),8000); sock.setTcpNoDelay(true);
      OutputStream out=sock.getOutputStream(); InputStream in=new BufferedInputStream(sock.getInputStream());
      String key=Base64.encodeToString(new byte[16],Base64.NO_WRAP);
      String req="GET /"+f+"/audio.ws?token="+URLEncoder.encode(token.getText().toString().trim(),"UTF-8")
        +" HTTP/1.1\r\nHost: "+host+":"+port+"\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
        +"Sec-WebSocket-Key: "+key+"\r\nSec-WebSocket-Version: 13\r\n\r\n";
      out.write(req.getBytes("UTF-8")); out.flush();
      StringBuilder head=new StringBuilder(); int c; String hs="";
      while(!hs.endsWith("\r\n\r\n") && (c=in.read())!=-1){ head.append((char)c); hs=head.toString(); }
      if(!hs.contains("101")) throw new IOException("audio handshake: "+hs.split("\r\n")[0]);
      int min=AudioTrack.getMinBufferSize(16000,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);
      track=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder()
          .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setAudioFormat(new AudioFormat.Builder().setSampleRate(16000)
          .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
        .setBufferSizeInBytes(Math.max(min,12800)).setTransferMode(AudioTrack.MODE_STREAM).build();
      track.play();
      runOnUiThread(()->status.setText(f+" sound ON"));
      byte[] hdr=new byte[2];
      while(soundOn){
        if(!readFully(in,hdr,2)) break;
        int op=hdr[0]&0x0F; long n=hdr[1]&0x7F;
        if(n==126){ byte[] e=new byte[2]; if(!readFully(in,e,2))break; n=((e[0]&0xFF)<<8)|(e[1]&0xFF); }
        else if(n==127){ byte[] e=new byte[8]; if(!readFully(in,e,8))break; n=0; for(byte x:e)n=(n<<8)|(x&0xFF); }
        byte[] data=new byte[(int)n]; if(!readFully(in,data,(int)n)) break;
        if(op==8) break;
        if(op==2 && !muted){
          if(volume!=1f){ for(int i=0;i+1<data.length;i+=2){
            int v=(short)((data[i]&0xFF)|((data[i+1]&0xFF)<<8));
            v=Math.max(-32768,Math.min(32767,(int)(v*volume)));
            data[i]=(byte)v; data[i+1]=(byte)(v>>8); } }
          track.write(data,0,data.length);
        }
      }
    }catch(Exception e){ if(soundOn) runOnUiThread(()->status.setText("Sound error: "+e.getMessage())); }
    finally{ try{ if(track!=null){track.stop();track.release();} }catch(Exception e){} stopAudio(); }
  }
  boolean readFully(InputStream in,byte[] b,int n) throws IOException{
    int got=0; while(got<n){ int r=in.read(b,got,n-got); if(r==-1) return false; got+=r; } return true; }
}
