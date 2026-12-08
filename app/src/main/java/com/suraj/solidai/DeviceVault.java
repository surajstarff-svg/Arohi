package com.suraj.solidai;
import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
public final class DeviceVault {
 private static final String ALIAS="jarvis_device_token_key", PREFS="jarvis_secure_store", TOKEN="device_token";
 private DeviceVault(){}
 private static SecretKey getKey() throws Exception {
  KeyStore store=KeyStore.getInstance("AndroidKeyStore"); store.load(null);
  if(store.containsAlias(ALIAS)) return ((KeyStore.SecretKeyEntry)store.getEntry(ALIAS,null)).getSecretKey();
  KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
  gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
   .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
   .setRandomizedEncryptionRequired(true).build());
  return gen.generateKey();
 }
 public static void save(Context c,String value) throws Exception {
  Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE,getKey());
  byte[] enc=cipher.doFinal(value.getBytes(StandardCharsets.UTF_8)), iv=cipher.getIV(), packed=new byte[iv.length+enc.length];
  System.arraycopy(iv,0,packed,0,iv.length); System.arraycopy(enc,0,packed,iv.length,enc.length);
  c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putString(TOKEN,Base64.encodeToString(packed,Base64.NO_WRAP)).apply();
 }
 public static String load(Context c) {
  try {
   String s=c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getString(TOKEN,""); if(s==null||s.isEmpty())return "";
   byte[] p=Base64.decode(s,Base64.NO_WRAP); if(p.length<=12)return "";
   byte[] iv=new byte[12],enc=new byte[p.length-12]; System.arraycopy(p,0,iv,0,12); System.arraycopy(p,12,enc,0,enc.length);
   Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.DECRYPT_MODE,getKey(),new GCMParameterSpec(128,iv));
   return new String(cipher.doFinal(enc),StandardCharsets.UTF_8);
  }catch(Exception e){return "";}
 }
 public static void clear(Context c) {
  c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().remove(TOKEN).apply();
  try{KeyStore k=KeyStore.getInstance("AndroidKeyStore");k.load(null);if(k.containsAlias(ALIAS))k.deleteEntry(ALIAS);}catch(Exception ignored){}
 }
}