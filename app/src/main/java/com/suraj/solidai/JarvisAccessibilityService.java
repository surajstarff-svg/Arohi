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
 public static boolean clickVisibleText(String target){
  JarvisAccessibilityService s=instance;if(s==null||target==null||target.trim().isEmpty())return false;
  String wanted=normal(target);if(isSensitiveAction(wanted))return false;
  AccessibilityNodeInfo root=s.getRootInActiveWindow();if(root==null)return false;
  List<AccessibilityNodeInfo> matches=new ArrayList<>();collect(root,wanted,matches);
  if(matches.size()!=1)return false;
  AccessibilityNodeInfo node=matches.get(0),clickable=node;
  while(clickable!=null&&!clickable.isClickable())clickable=clickable.getParent();
  return clickable!=null&&clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK);
 }
 private static void collect(AccessibilityNodeInfo n,String wanted,List<AccessibilityNodeInfo> out){
  if(n==null||out.size()>1||!n.isVisibleToUser())return;
  CharSequence t=n.getText(),d=n.getContentDescription();
  if(wanted.equals(normal(t==null?"":t.toString()))||wanted.equals(normal(d==null?"":d.toString())))out.add(AccessibilityNodeInfo.obtain(n));
  for(int i=0;i<n.getChildCount()&&out.size()<=1;i++)collect(n.getChild(i),wanted,out);
 }
 public static boolean scrollOrSwipe(String direction){
  // Use one consistent physical gesture for every app. Accessibility ACTION_SCROLL_FORWARD
  // can target an unintended nested container (for example WhatsApp's status/tab carousel).
  // A controlled swipe avoids accidentally scrolling a horizontal child when the user
  // explicitly asked for vertical movement.
  return swipe(direction);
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