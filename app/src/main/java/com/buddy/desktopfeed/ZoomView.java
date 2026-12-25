package com.buddy.desktopfeed;
import android.content.Context; import android.graphics.*; import android.graphics.drawable.Drawable;
import android.view.*; import android.widget.ImageView;
public class ZoomView extends ImageView {
  public interface TapListener{ void onTap(float fx,float fy); }
  TapListener tapListener; float zoom=1f, panX=0f, panY=0f, lastX, lastY; boolean dragging=false;
  ScaleGestureDetector scaler; GestureDetector gestures;
  public ZoomView(Context c){ super(c); setScaleType(ScaleType.MATRIX);
    scaler=new ScaleGestureDetector(c,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
      public boolean onScale(ScaleGestureDetector d){ setZoomAt(zoom*d.getScaleFactor(),d.getFocusX(),d.getFocusY()); return true; }});
    gestures=new GestureDetector(c,new GestureDetector.SimpleOnGestureListener(){
      public boolean onDown(MotionEvent e){ return true; }
      public boolean onDoubleTap(MotionEvent e){ if(zoom>1.01f) resetZoom(); else setZoomAt(2.5f,e.getX(),e.getY()); return true; }
      public boolean onSingleTapConfirmed(MotionEvent e){
        if(tapListener!=null){ float[] f=toFraction(e.getX(),e.getY()); if(f!=null) tapListener.onTap(f[0],f[1]); }
        return true; }});
  }
  public void setTapListener(TapListener t){ tapListener=t; }
  public float getZoom(){ return zoom; }
  public void resetZoom(){ zoom=1f; panX=0f; panY=0f; applyMatrix(); }
  public void zoomBy(float f){ setZoomAt(zoom*f,getWidth()/2f,getHeight()/2f); }
  void setZoomAt(float nz,float fx,float fy){ nz=Math.max(1f,Math.min(6f,nz)); if(nz==zoom) return;
    float cx=getWidth()/2f, cy=getHeight()/2f, r=nz/zoom;
    panX=(fx-cx)-(fx-cx-panX)*r; panY=(fy-cy)-(fy-cy-panY)*r; zoom=nz;
    if(zoom<=1.01f){ zoom=1f; panX=0f; panY=0f; } clampPan(); applyMatrix(); }
  float fit(){ Drawable d=getDrawable(); if(d==null||d.getIntrinsicWidth()<=0) return 1f;
    return Math.min((float)getWidth()/d.getIntrinsicWidth(),(float)getHeight()/d.getIntrinsicHeight()); }
  void clampPan(){ Drawable d=getDrawable(); if(d==null) return; float s=fit()*zoom;
    float mx=Math.max(0,(d.getIntrinsicWidth()*s-getWidth())/2f);
    float my=Math.max(0,(d.getIntrinsicHeight()*s-getHeight())/2f);
    panX=Math.max(-mx,Math.min(mx,panX)); panY=Math.max(-my,Math.min(my,panY)); }
  void applyMatrix(){ Drawable d=getDrawable(); if(d==null||getWidth()==0) return; clampPan();
    Matrix m=new Matrix(); float s=fit()*zoom;
    m.postTranslate(-d.getIntrinsicWidth()/2f,-d.getIntrinsicHeight()/2f);
    m.postScale(s,s); m.postTranslate(getWidth()/2f+panX,getHeight()/2f+panY); setImageMatrix(m); }
  public float[] toFraction(float x,float y){ Drawable d=getDrawable(); if(d==null) return null;
    float s=fit()*zoom; float ix=(x-getWidth()/2f-panX)/s+d.getIntrinsicWidth()/2f;
    float iy=(y-getHeight()/2f-panY)/s+d.getIntrinsicHeight()/2f;
    float fx=ix/d.getIntrinsicWidth(), fy=iy/d.getIntrinsicHeight();
    if(fx<0||fx>1||fy<0||fy>1) return null; return new float[]{fx,fy}; }
  protected void onLayout(boolean ch,int l,int t,int r,int b){ super.onLayout(ch,l,t,r,b); applyMatrix(); }
  public void setImageBitmap(Bitmap bm){ super.setImageBitmap(bm); applyMatrix(); }
  public boolean onTouchEvent(MotionEvent e){ scaler.onTouchEvent(e); gestures.onTouchEvent(e);
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_DOWN: lastX=e.getX(); lastY=e.getY(); dragging=true; break;
      case MotionEvent.ACTION_POINTER_DOWN: dragging=false; break;
      case MotionEvent.ACTION_MOVE:
        if(dragging&&zoom>1.01f&&e.getPointerCount()==1&&!scaler.isInProgress()){
          panX+=e.getX()-lastX; panY+=e.getY()-lastY; applyMatrix(); }
        lastX=e.getX(); lastY=e.getY(); break;
      case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL: dragging=false; break; }
    return true; }
}
