package digi.test;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.graphics.Bitmap;
import java.io.*;

/** Only for the disposable emulator. Send each burst in one process so adb startup is outside the gesture. */
public final class GestureProbe extends Instrumentation {
    private String chat(String message)throws Exception{
        ClassLoader loader=target.getClassLoader();
        Class<?> brain=loader.loadClass("com.francorolhaiser.digi.phone.brain.LocalBrain");
        Class<?> fn=loader.loadClass("kotlin.jvm.functions.Function1");
        java.util.concurrent.CountDownLatch done=new java.util.concurrent.CountDownLatch(1);
        String[] answer={""};
        Object callback=java.lang.reflect.Proxy.newProxyInstance(loader,new Class<?>[]{fn},(obj,method,args)->{
            if(method.getName().equals("invoke")){answer[0]=String.valueOf(args[0]);done.countDown();}
            return null;
        });
        if(!Boolean.TRUE.equals(brain.getMethod("chat",Context.class,String.class,fn).invoke(brain.getField("INSTANCE").get(null),target,message,callback)))throw new Exception("Busy");
        if(!done.await(30,java.util.concurrent.TimeUnit.SECONDS))throw new Exception("Timeout");
        return answer[0];
    }
    private void verify(String question,String expected)throws Exception{
        String got=chat(question);
        if(!got.contains(expected))throw new Exception(question+" => "+got);
    }
    private long down;
    private UiAutomation ui;
    private Context target;
    private void point(int action,float x,float y){
        long now=SystemClock.uptimeMillis();
        if(action==MotionEvent.ACTION_DOWN)down=now;
        MotionEvent e=MotionEvent.obtain(down,now,action,x,y,0);
        e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try{sendPointerSync(e);}finally{e.recycle();}
    }
    private void tap(){
        point(0,415,810);SystemClock.sleep(28);point(1,415,810);
    }
    private void shot(String name)throws Exception{
        Bitmap b=ui.takeScreenshot();
        if(b==null)return;
        try(FileOutputStream f=new FileOutputStream(new File(target.getExternalFilesDir(null),name+".png"))){
            b.compress(Bitmap.CompressFormat.PNG,100,f);
        }finally{b.recycle();}
    }
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            target=getTargetContext();ui=getUiAutomation();
            String base="com.francorolhaiser.digi.phone.";
            startActivitySync(new Intent().setClassName(target,base+"PhoneActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            target.startForegroundService(new Intent().setClassName(target,base+"FloatingDigiService"));
            SystemClock.sleep(3500);
            // Synthetic invitation in the disposable emulator only, without any model download.
            SharedPreferences memory=target.getSharedPreferences("digi_brain_v06",0);
            long stamp=System.currentTimeMillis();
            memory.edit().putLong("invite_at",stamp).putString("invite","Hola, ¿cómo estás?")
                .putBoolean("enabled",true).putBoolean("social",true).putLong("last_contact",stamp-55*60000L).commit();
            SystemClock.sleep(3000);shot("greeting");
            result.putString("greeting",memory.getLong("invite_shown",0)==stamp?"visible":"missing");
            memory.edit().putString("invite","").putBoolean("enabled",false).putBoolean("social",false).commit();
            SystemClock.sleep(800);
            tap();SystemClock.sleep(65);tap();
            SystemClock.sleep(1700);shot("double-tap");
            // Close the quick chat by tapping the pet twice.
            tap();SystemClock.sleep(65);tap();SystemClock.sleep(1200);
            point(0,415,810);point(2,340,810);SystemClock.sleep(400);shot("held");
            point(2,415,810);SystemClock.sleep(350);
            for(int i=0;i<6;i++){
                SystemClock.sleep(78);
                point(2,i%2==0?320:415,810);
            }
            SystemClock.sleep(160);shot("shaken");
            point(2,300,810);point(1,300,810);
            SystemClock.sleep(3500);shot("refuge");
            verify("Agranda tu widget","72 dp");
            SystemClock.sleep(1300);shot("larger");
            if(target.getSharedPreferences("phone_v04",0).getInt("pet_size",0)!=72)throw new Exception("size");
            verify("Deshaz lo último","Deshecho");
            verify("Crea carpeta ideas","Guardado");
            verify("Guarda nota ideas/radio: antena","Guardado");
            verify("Borra nota ideas/radio","Elimin");
            verify("Deshaz lo último","Deshecho");
            verify("Lee nota ideas/radio","antena");
            verify("Lee archivo ../identity","detenido");
            verify("No me molestes durante dos horas","120 min");
            verify("Hazte más pequeño y ve a dormir","Descanso iniciado");
            if(!memory.getBoolean("manual_sleep",false)||!memory.getString("active_chat","").equals("[]"))throw new Exception("sleep");
            verify("Despierta","despierto");
            String saved=memory.getString("chat","");
            target.startForegroundService(new Intent().setClassName(target,base+"brain.LabService").putExtra("mode","actions"));
            File report=new File(target.getFilesDir(),"digi-lab.json");
            for(int i=0;i<40;i++){SystemClock.sleep(500);if(report.exists()&&new org.json.JSONObject(new String(java.nio.file.Files.readAllBytes(report.toPath()))).optString("status").equals("complete"))break;}
            org.json.JSONArray rows=new org.json.JSONObject(new String(java.nio.file.Files.readAllBytes(report.toPath()))).getJSONArray("turns");
            if(rows.length()!=11||!saved.equals(memory.getString("chat","")))throw new Exception("lab isolation");
            for(int i=0;i<rows.length();i++)if(!rows.getJSONObject(i).getBoolean("passed"))throw new Exception(rows.getJSONObject(i).toString());
            result.putString("stream","Digi Android agent verification OK");
            finish(Activity.RESULT_OK,result);
        }catch(Throwable t){
            result.putString("stream",android.util.Log.getStackTraceString(t));
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
