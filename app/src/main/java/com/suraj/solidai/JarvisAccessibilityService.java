package com.suraj.solidai;
import android.accessibilityservice.AccessibilityService;
import android.os.Bundle;
import android.graphics.Path;
import android.accessibilityservice.GestureDescription;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
public class JarvisAccessibilityService extends AccessibilityService {
 private static volatile JarvisAccessibilityService instance;
 @Override protected void onServiceConnected(){super.onServiceConnected();instance=this;}
 @Override public void onAccessibilityEvent(AccessibilityEvent event){}
 @Override public void onInterrupt(){instance=null;}
 @Override public void onDestroy(){if(instance==this)instance=null;super.onDestroy();}
 public static boolean isConnected(){return instance!=null;}
 public static String readVisibleScreenText(){
  JarvisAccessibilityService s=instance;if(s==null)return "";
  AccessibilityNodeInfo root=s.getRootInActiveWindow();if(root==null)return "";
  java.util.LinkedHashSet<String> lines=new java.util.LinkedHashSet<>();
  collectVisibleText(root,lines);
  StringBuilder out=new StringBuilder();
  for(String line:lines){
   if(line.isEmpty())continue;
   if(out.length()>0)out.append(". ");
   if(out.length()+line.length()>1800)break;
   out.append(line);
  }
  return out.toString().trim();
 }
 private static void collectVisibleText(AccessibilityNodeInfo node,java.util.Set<String> out){
  if(node==null||!node.isVisibleToUser()||out.size()>80)return;
  CharSequence text=node.getText(),desc=node.getContentDescription();
  addScreenText(out,text==null?"":text.toString());
  addScreenText(out,desc==null?"":desc.toString());
  for(int i=0;i<node.getChildCount()&&out.size()<=80;i++)collectVisibleText(node.getChild(i),out);
 }
 private static void addScreenText(java.util.Set<String> out,String value){
  if(value==null)return;
  String clean=value.replaceAll("\\s+"," ").trim();
  if(clean.length()>1&&!clean.matches("[0-9]{1,3}"))out.add(clean);
 }
 public static boolean clickVisibleText(String target){
  JarvisAccessibilityService s=instance;if(s==null||target==null||target.trim().isEmpty())return false;
  String wanted=normal(target);if(wanted.isEmpty()||isSensitiveAction(wanted))return false;
  AccessibilityNodeInfo root=s.getRootInActiveWindow();if(root==null)return false;
  List<AccessibilityNodeInfo> exact=new ArrayList<>();collectMatches(root,wanted,exact,false);
  List<AccessibilityNodeInfo> matches=exact;
  // A shortened spoken name may match a longer visible label, but only when unique.
  if(matches.isEmpty()) { matches=new ArrayList<>(); collectMatches(root,wanted,matches,true); }
  if(matches.size()!=1)return false;
  AccessibilityNodeInfo node=matches.get(0),clickable=node;
  while(clickable!=null&&!clickable.isClickable())clickable=clickable.getParent();
  return clickable!=null&&clickable.isEnabled()
      &&clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK);
 }
 private static void collectMatches(AccessibilityNodeInfo n,String wanted,List<AccessibilityNodeInfo> out,boolean partial){
  if(n==null||out.size()>1||!n.isVisibleToUser())return;
  CharSequence t=n.getText(),d=n.getContentDescription();
  String text=normal(t==null?"":t.toString()),desc=normal(d==null?"":d.toString());
  boolean match=partial
      ? ((!text.isEmpty()&&(text.startsWith(wanted)||text.endsWith(" "+wanted)))
         ||(!desc.isEmpty()&&(desc.startsWith(wanted)||desc.endsWith(" "+wanted))))
      : (wanted.equals(text)||wanted.equals(desc));
  // Count a node once even when both its text and content description are identical.
  if(match)out.add(AccessibilityNodeInfo.obtain(n));
  for(int i=0;i<n.getChildCount()&&out.size()<=1;i++)collectMatches(n.getChild(i),wanted,out,partial);
 }
 public static boolean scrollOrSwipe(String direction){
  JarvisAccessibilityService s=instance;
  if(s==null||direction==null)return false;
  if("down".equals(direction)||"up".equals(direction)){
   AccessibilityNodeInfo root=s.getRootInActiveWindow();
   AccessibilityNodeInfo target=largestScrollable(root);
   if(target!=null){
    int action="down".equals(direction)
        ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD;
    if(target.performAction(action))return true;
   }
  }
  return swipe(direction);
 }
 private static AccessibilityNodeInfo largestScrollable(AccessibilityNodeInfo node){
  if(node==null||!node.isVisibleToUser())return null;
  AccessibilityNodeInfo best=node.isScrollable()?AccessibilityNodeInfo.obtain(node):null;
  android.graphics.Rect bestBounds=new android.graphics.Rect();
  if(best!=null)best.getBoundsInScreen(bestBounds);
  int bestArea=bestBounds.width()*bestBounds.height();
  for(int i=0;i<node.getChildCount();i++){
   AccessibilityNodeInfo candidate=largestScrollable(node.getChild(i));
   if(candidate!=null){
    android.graphics.Rect bounds=new android.graphics.Rect();candidate.getBoundsInScreen(bounds);
    int area=bounds.width()*bounds.height();
    if(area>bestArea){best=candidate;bestArea=area;}
   }
  }
  return best;
 }
 private static boolean scrollNode(AccessibilityNodeInfo node,int action){
  if(node==null||!node.isVisibleToUser())return false;
  if(node.isScrollable()&&node.performAction(action))return true;
  for(int i=0;i<node.getChildCount();i++){
   if(scrollNode(node.getChild(i),action))return true;
  }
  return false;
 }
 public static boolean swipe(String direction){
  JarvisAccessibilityService s=instance;
  if(s==null||direction==null)return false;
  android.util.DisplayMetrics dm=s.getResources().getDisplayMetrics();
  float w=dm.widthPixels,h=dm.heightPixels,cx=w*0.5f,cy=h*0.5f;
  // "Scroll down" means move to later/lower content: swipe the finger upward.
  // "Scroll up" means move to earlier/upper content: swipe the finger downward.
  float sx=cx,sy=h*0.78f,ex=cx,ey=h*0.22f;
  switch(direction){
   case "down": break;
   case "up": sy=h*0.22f;ey=h*0.78f;break;
   case "left": sx=w*0.82f;ex=w*0.18f;sy=cy;ey=cy;break;
   case "right": sx=w*0.18f;ex=w*0.82f;sy=cy;ey=cy;break;
   default:return false;
  }
  Path path=new Path();path.moveTo(sx,sy);path.lineTo(ex,ey);
  GestureDescription.StrokeDescription stroke=new GestureDescription.StrokeDescription(path,0,420);
  return s.dispatchGesture(new GestureDescription.Builder().addStroke(stroke).build(),null,null);
 }
 public static boolean typeIntoFocusedField(String value){
  JarvisAccessibilityService s=instance;if(s==null||value==null||value.length()>2000)return false;
  AccessibilityNodeInfo root=s.getRootInActiveWindow();if(root==null)return false;
  AccessibilityNodeInfo f=root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
  if(f==null||!f.isEditable()||!f.isEnabled()||f.isPassword())return false;
  Bundle b=new Bundle();b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value);
  return f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,b);
 }
 private static String normal(String v){
  String value=v==null?"":v.toLowerCase(Locale.ROOT);
  // Match spoken Hindi names to Latin-script labels in apps (e.g. "सूरज पोरवाल"
  // to "Suraj Porwal"). Transliteration is local and does not send screen text online.
  if(android.os.Build.VERSION.SDK_INT>=24){
   try{
    value=android.icu.text.Transliterator.getInstance("Devanagari-Latin; Latin-ASCII")
      .transliterate(value).toLowerCase(Locale.ROOT);
   }catch(Exception ignored){}
  }
  return value.replace('v','w').replaceAll("[^\\p{L}\\p{N}]+"," ").replaceAll("\\s+"," ").trim();
 }
 private static boolean isSensitiveAction(String v){
  String[] blocked={"send","भेज","pay","भुगतान","खरीद","buy","purchase","delete","डिलीट","हटाएँ","हटाओ","transfer","ट्रांसफर","post","publish","प्रकाशित","submit","जमा करें","confirm","पुष्टि"};
  for(String x:blocked)if(v.contains(x))return true;return false;
 }
}