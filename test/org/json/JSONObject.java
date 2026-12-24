package org.json;
import java.util.*;
public class JSONObject {
 private final Map<String,Object> m=new LinkedHashMap<>();
 public JSONObject(){}
 public JSONObject(String s){s=s.trim(); if(s.startsWith("{")&&s.endsWith("}")){String b=s.substring(1,s.length()-1).trim();if(!b.isEmpty())for(String p:b.split(",")){String[] kv=p.split(":",2);m.put(unq(kv[0].trim()),val(kv[1].trim()));}}}
 private static String unq(String s){return s.replaceAll("^\"|\"$","");} private static Object val(String s){if(s.startsWith("\""))return unq(s);try{return Integer.valueOf(s);}catch(Exception e){return s;}}
 public JSONObject put(String k,Object v){m.put(k,v);return this;} public boolean has(String k){return m.containsKey(k);} public Object opt(String k){return m.get(k);} public String optString(String k,String d){Object v=m.get(k);return v==null?d:String.valueOf(v);} public String toString(){StringJoiner j=new StringJoiner(",","{","}");for(String k:m.keySet()){Object v=m.get(k);j.add("\""+k+"\":"+(v instanceof String?"\""+v+"\"":v.toString()));}return j.toString();}
}
