package de.local.tapoviewer;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.Switch;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class CameraEditorDeviceTest {
    @Test public void existingCameraOpensWithoutKeyboardAndSavesChanges() throws Exception {
        Instrumentation instrumentation=InstrumentationRegistry.getInstrumentation();
        Context context=instrumentation.getTargetContext();
        CameraRepository repository=new CameraRepository(context);
        Camera camera=new Camera("192.0.2.8","Editor-Test","Lokaler Gerätetest",false);
        camera.id=UUID.randomUUID().toString();
        repository.upsert(camera);
        CameraEditorActivity screen=null;
        try {
            screen=(CameraEditorActivity)instrumentation.startActivitySync(
                    new Intent(context,CameraEditorActivity.class).putExtra("id",camera.id)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            CameraEditorActivity editor=screen;
            instrumentation.runOnMainSync(()->{
                assertFalse(editor.getCurrentFocus() instanceof EditText);
                if(Build.VERSION.SDK_INT>=30){
                    WindowInsets insets=editor.getWindow().getDecorView().getRootWindowInsets();
                    if(insets!=null)assertFalse(insets.isVisible(WindowInsets.Type.ime()));
                }
            });

            Switch favorite=(Switch)field(editor,"favorite");
            instrumentation.runOnMainSync(()->favorite.setChecked(true));
            awaitCamera(repository,camera.id,saved->saved.favorite);

            EditText name=(EditText)field(editor,"name");
            instrumentation.runOnMainSync(()->{
                name.requestFocus();
                name.setText("Editor-Test umbenannt");
                favorite.requestFocus();
            });
            awaitCamera(repository,camera.id,saved->saved.name.equals("Editor-Test umbenannt"));

            EditText host=(EditText)field(editor,"host");
            instrumentation.runOnMainSync(()->{
                host.requestFocus();
                host.setText("...");
                host.setText("");
                favorite.requestFocus();
            });
            CountDownLatch paused=new CountDownLatch(1);
            android.app.Application.ActivityLifecycleCallbacks lifecycle=new android.app.Application.ActivityLifecycleCallbacks(){
                @Override public void onActivityPaused(android.app.Activity activity){if(activity==editor)paused.countDown();}
                @Override public void onActivityCreated(android.app.Activity activity,android.os.Bundle state){}
                @Override public void onActivityStarted(android.app.Activity activity){}
                @Override public void onActivityResumed(android.app.Activity activity){}
                @Override public void onActivityStopped(android.app.Activity activity){}
                @Override public void onActivitySaveInstanceState(android.app.Activity activity,android.os.Bundle state){}
                @Override public void onActivityDestroyed(android.app.Activity activity){}
            };
            editor.getApplication().registerActivityLifecycleCallbacks(lifecycle);
            try{
                instrumentation.runOnMainSync(editor::finish);
                assertTrue(paused.await(4,TimeUnit.SECONDS));
            }finally{
                editor.getApplication().unregisterActivityLifecycleCallbacks(lifecycle);
            }
            assertEquals(camera.ip,repository.find(camera.id).ip);
        } finally {
            if(screen!=null&&!screen.isFinishing()){
                instrumentation.runOnMainSync(screen::finish);
            }
            instrumentation.waitForIdleSync();
            repository.remove(camera.id);
        }
    }

    private static Object field(CameraEditorActivity editor,String name) throws Exception {
        Field field=CameraEditorActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(editor);
    }

    private static void awaitCamera(CameraRepository repository,String id,Predicate<Camera> condition) {
        long deadline=SystemClock.elapsedRealtime()+4000;
        do {
            if(condition.test(repository.find(id)))return;
            SystemClock.sleep(60);
        } while(SystemClock.elapsedRealtime()<deadline);
        fail("Änderung wurde nicht automatisch gespeichert");
    }
}
