package android.graphics;
import java.awt.*; import java.awt.geom.*; import java.util.*;
public class Canvas { public final Graphics2D g; final Deque<Shape> st=new ArrayDeque<>(); public Canvas(java.awt.image.BufferedImage b){g=b.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,RenderingHints.VALUE_FRACTIONALMETRICS_ON); g.setClip(0,0,b.getWidth(),b.getHeight());}
 public void drawRect(RectF r,Paint p){drawRect(r.left,r.top,r.right,r.bottom,p);} public void drawRect(float l,float t,float r,float b,Paint p){g.setColor(new Color(p.color,true)); g.fill(new Rectangle2D.Float(l,t,r-l,b-t));}
 public void drawRoundRect(RectF r,float x,float y,Paint p){g.setColor(new Color(p.color,true)); g.fill(new RoundRectangle2D.Float(r.left,r.top,r.right-r.left,r.bottom-r.top,x*2,y*2));}
 public void drawRoundRect(float l,float t,float r,float b,float x,float y,Paint p){drawRoundRect(new RectF(l,t,r,b),x,y,p);}
 public Canvas(Graphics2D g){this.g=g;}
 public void drawText(String s,float x,float y,Paint p){g.setColor(new Color(p.color,true)); g.setFont(p.font()); float w=p.measureText(s); g.drawString(s,p.align==Paint.Align.LEFT?x:p.align==Paint.Align.CENTER?x-w/2:x-w,y);}
 public void drawLine(float a,float b,float c,float d,Paint p){g.setColor(new Color(p.color,true)); g.setStroke(new BasicStroke(p.stroke)); g.draw(new Line2D.Float(a,b,c,d));}
 public int save(){st.push(g.getClip());return 0;} public void restore(){g.setClip(st.pop());} public boolean clipRect(float l,float t,float r,float b){g.clip(new Rectangle2D.Float(l,t,r-l,b-t));return true;} }
