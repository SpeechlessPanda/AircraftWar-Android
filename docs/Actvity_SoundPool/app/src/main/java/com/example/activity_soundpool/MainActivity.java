package com.example.activity_soundpool;

import androidx.appcompat.app.AppCompatActivity;

import android.os.Bundle;
import android.annotation.TargetApi;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.SoundPool;
import android.os.Build;
import android.view.View;
import android.widget.Button;
import java.util.HashMap;

public class MainActivity extends AppCompatActivity {

    SoundPool mysp;
    HashMap<Integer, Integer> soundPoolMap;
    private Button button1,button2,button3,button4;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        button1 = (Button) this.findViewById(R.id.btn_sp1);
        button2 = (Button) this.findViewById(R.id.btn_sp2);
        button3 = (Button) this.findViewById(R.id.btn_sp3);
        button4 = (Button) this.findViewById(R.id.btn_sp4);
        button1.setOnClickListener(new BtnOnClk());
        button2.setOnClickListener(new BtnOnClk());
        button3.setOnClickListener(new BtnOnClk());
        button4.setOnClickListener(new BtnOnClk());

        createSoundPool();    //创建SoundPool对象

        soundPoolMap = new HashMap<Integer,Integer>();
        soundPoolMap.put(1,mysp.load(this,R.raw.dingdong,1));
        soundPoolMap.put(2,mysp.load(this,R.raw.dingling,1));
        soundPoolMap.put(3,mysp.load(this,R.raw.guzhang,1));
        soundPoolMap.put(4,mysp.load(this,R.raw.backsound,1));

    }

    @TargetApi(Build.VERSION_CODES.LOLLIPOP)
    private void createSoundPool() {
        if (mysp == null) {
            // Android 5.0 及 之后版本
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
                AudioAttributes audioAttributes = null;
                audioAttributes = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build();
                mysp = new SoundPool.Builder()
                        .setMaxStreams(10)
                        .setAudioAttributes(audioAttributes)
                        .build();
            } else { //Android 5.0 以前版本
                mysp = new SoundPool(10, AudioManager.STREAM_MUSIC, 0);  // 创建SoundPool
            }
        }
    }

    private class BtnOnClk implements View.OnClickListener{
        @Override
        public void onClick(View v) {
            if(v.getId() == R.id.btn_sp1){
                mysp.play(soundPoolMap.get(1),1,1,0,0,1.2f);
            }
            if(v.getId() == R.id.btn_sp2){
                mysp.play(soundPoolMap.get(2),1,1,0,0,1);
            }
            if(v.getId() == R.id.btn_sp3){
                mysp.play(soundPoolMap.get(3),1,1,0,0,0.8f);
            }
            if(v.getId() == R.id.btn_sp4){
                mysp.play(soundPoolMap.get(4),1,1,0,0,1);
            }

        }

    }

}