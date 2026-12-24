package com.example.cfstag;
import javax.crypto.Cipher; import javax.crypto.spec.SecretKeySpec; import java.nio.charset.StandardCharsets; import java.util.Arrays; import java.util.Locale;
/** CFS MIFARE Classic payload and key logic matching upstream DnG-Crafts/K2-RFID. */
public final class TagLogic {
 private TagLogic(){} private static final byte[] UID_KEY="q3bu^t1nqfZ(pf$1".getBytes(StandardCharsets.US_ASCII), DATA_KEY="H@CFkRnz@KAtBJp2".getBytes(StandardCharsets.US_ASCII);
 public static byte[] deriveKey(byte[] uid){if(uid==null||uid.length<4)throw new IllegalArgumentException("UID needs at least four bytes");byte[] b=new byte[16];for(int i=0;i<16;i++)b[i]=uid[i%4];return Arrays.copyOf(aes(b,UID_KEY,Cipher.ENCRYPT_MODE),6);}
 public static byte[] encrypt(byte[] in){return aes(in,DATA_KEY,Cipher.ENCRYPT_MODE);} public static byte[] decrypt(byte[] in){return aes(in,DATA_KEY,Cipher.DECRYPT_MODE);}
 private static byte[] aes(byte[] in,byte[] key,int mode){try{if(in==null||in.length%16!=0)throw new IllegalArgumentException("AES input must be 16-byte aligned");Cipher c=Cipher.getInstance("AES/ECB/NoPadding");c.init(mode,new SecretKeySpec(key,"AES"));return c.doFinal(in);}catch(RuntimeException e){throw e;}catch(Exception e){throw new IllegalStateException(e);}}
 /** 48-byte upstream payload: AB124+0276+A2+1+material(5)+0+color(6)+length(4)+serial(6)+reserve(14)+printer type follows. */
 public static String buildPayload(String id,String color,String len){return buildPayload(id,color,len,"K2");}
 public static String buildPayload(String id,String color,String len,String printer){if(id==null||!id.matches("[0-9]{5}"))throw new IllegalArgumentException("Material-ID must be five digits");if(color==null||!color.matches("(?i)[0-9a-f]{6}"))throw new IllegalArgumentException("Color must be six hex digits");if(len==null||!len.matches("[0-9]{4}"))throw new IllegalArgumentException("Spool length must be four digits");String p="AB1240276A2"+"1"+id+"0"+color.toUpperCase(Locale.ROOT)+len+"000001"+"00000000000000"+(printer==null?"":printer);if(p.length()<48)throw new IllegalStateException("upstream payload short");return p;}
 public static byte[] payloadBytes(String p){if(p==null||p.length()>96)throw new IllegalArgumentException("payload length");byte[] out=new byte[96];Arrays.fill(out,(byte)' ');byte[] b=p.getBytes(StandardCharsets.US_ASCII);System.arraycopy(b,0,out,0,b.length);return out;}
 public static String materialId(String p){return p.substring(12,17);} public static String color(String p){return p.substring(18,24);} public static String length(String p){return p.substring(24,28);}
 public static String gramsToLen(int g){return String.format(Locale.ROOT,"%04d",Math.min(9999,Math.max(0,(int)Math.round(g*.33))));}
 public static String encodeRemaining(int g){return String.format(Locale.ROOT,"REM%05d",Math.min(99999,Math.max(0,g)));} public static int decodeRemaining(String s){if(s==null||!s.startsWith("REM")||s.length()<8)return -1;try{return Integer.parseInt(s.substring(3,8));}catch(Exception e){return -1;}}
 public static int subtract(int cur,int used){return (int)Math.max(0L,(long)cur-Math.max(0L,(long)used));} public static String hex(byte[] a){StringBuilder s=new StringBuilder();for(byte b:a)s.append(String.format(Locale.ROOT,"%02X",b&255));return s.toString();}
}
