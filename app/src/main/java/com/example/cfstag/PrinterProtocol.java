package com.example.cfstag;
import org.json.JSONObject;
/** Only commands/fields documented in ha_creality_ws proto.md. */
public final class PrinterProtocol {
 private PrinterProtocol(){}
 public static JSONObject set(String key,Object value)throws Exception{return new JSONObject().put("method","set").put("params",new JSONObject().put(key,value));}
 public static JSONObject get(String key)throws Exception{return new JSONObject().put("method","get").put("params",new JSONObject().put(key,1));}
 public static JSONObject bed(double c,int index)throws Exception{if(c<0||c>120||index<0||index>3)throw new IllegalArgumentException("bed target/index out of range");return set("bedTempControl",new JSONObject().put("num",index).put("val",c));}
 public static JSONObject nozzle(double c)throws Exception{if(c<0||c>300)throw new IllegalArgumentException("nozzle target out of range");return set("nozzleTempControl",c);}
 public static JSONObject speed(int p)throws Exception{if(p<10||p>300)throw new IllegalArgumentException("speed 10..300");return set("setFeedratePct",p);}
 public static JSONObject fan(int ch,int value)throws Exception{if(ch<0||ch>5||value<0||value>255)throw new IllegalArgumentException("fan range");return set("gcodeCmd","M106 P"+ch+" S"+value);}
 public static JSONObject command(String s)throws Exception{return new JSONObject(s);}
 public static String val(JSONObject o,String k){return o.has(k)?String.valueOf(o.opt(k)):"—";}
 public static String state(JSONObject o){String remaining=o.has("printLeftTime")?val(o,"printLeftTime"):val(o,"printTimeLeft");return "State: "+val(o,"state")+" / "+val(o,"deviceState")+"\nFile: "+o.optString("printFileName","—")+"\nProgress: "+val(o,"printProgress")+"%\nLayer: "+val(o,"layer")+" / "+val(o,"TotalLayer")+"\nRemaining: "+remaining+" s\nNozzle: "+val(o,"nozzleTemp")+"° / "+val(o,"nozzleTempControl")+"°\nBed: "+val(o,"bedTemp0")+"° / "+val(o,"bedTempControl")+"°\nCFS: "+val(o,"boxsInfo");}
}
