package android.graphics;
import java.awt.font.*;
public class Paint { public static final int ANTI_ALIAS_FLAG=1,SUBPIXEL_TEXT_FLAG=128; public enum Align{LEFT,CENTER,RIGHT}
 int color; float stroke=1; public void setStrokeWidth(float w){stroke=w;} public float getStrokeWidth(){return stroke;} Typeface tf; float size=12; Align align=Align.LEFT; static final FontRenderContext C=new FontRenderContext(null,true,true);
 public Paint(int f){} public void setColor(int c){color=c;} public int getColor(){return color;} public Typeface setTypeface(Typeface t){tf=t;return t;} public Typeface getTypeface(){return tf;} public void setTextSize(float s){size=s;} public float getTextSize(){return size;} public void setTextAlign(Align a){align=a;} public Align getTextAlign(){return align;}
 java.awt.Font font(){return tf.f.deriveFont(size);} public float ascent(){return -0.927f*size;} public float descent(){return 0.244f*size;} public float measureText(String s){return (float)font().getStringBounds(s,C).getWidth();} public float measureText(String s,int a,int b){return measureText(s.substring(a,b));} }
