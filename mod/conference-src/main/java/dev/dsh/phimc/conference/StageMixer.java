package dev.dsh.phimc.conference;

import javax.sound.sampled.*;
import java.util.*;
import java.util.concurrent.*;

/** A bounded, one-device stereo mixer for PCM from multiple nearby channels.
 * No Minecraft/client API calls on the audio thread. */
final class StageMixer {
    private static final int N=StageWire.SAMPLES;
    private final Map<String,ArrayBlockingQueue<byte[]>> queues=new ConcurrentHashMap<>();
    private final Set<String> primed=ConcurrentHashMap.newKeySet();
    private volatile Map<String,StageMath.Stereo> gains=Map.of();
    private volatile boolean running;
    private volatile boolean unavailable;
    void audio(String id,byte[] pcm){
        if(pcm.length!=N*2||!gains.containsKey(id))return;
        var queue=queues.computeIfAbsent(id,x->new ArrayBlockingQueue<>(6));
        if(!queue.offer(pcm)){queue.poll();queue.offer(pcm);}
        start();
    }
    void gains(Map<String,StageMath.Stereo> next){
        gains=Map.copyOf(next);
        queues.keySet().removeIf(id->!next.containsKey(id));
        primed.removeIf(id->!next.containsKey(id));
    }
    void clear(String id){queues.remove(id);primed.remove(id);}
    void reset(){gains=Map.of();queues.clear();primed.clear();}
    boolean unavailable(){return unavailable;}
    private synchronized void start(){
        if(running||unavailable)return;running=true;
        Thread t=new Thread(this::loop,"phimcstage-spatial-audio");t.setDaemon(true);t.start();
    }
    private void loop(){
        AudioFormat fmt=new AudioFormat(StageWire.RATE,16,2,true,false);
        try(SourceDataLine line=AudioSystem.getSourceDataLine(fmt)){
            line.open(fmt,N*4*3);line.start();
            int[] left=new int[N],right=new int[N];byte[] out=new byte[N*4];
            long idle=System.nanoTime();
            while(true){
                var current=gains;
                Arrays.fill(left,0);Arrays.fill(right,0);
                boolean any=false;
                for(var e:current.entrySet()){
                    var q=queues.get(e.getKey());if(q==null)continue;
                    if(!primed.contains(e.getKey())){if(q.size()<2)continue;primed.add(e.getKey());}
                    byte[] pcm=q.poll();
                    if(pcm==null){primed.remove(e.getKey());continue;}
                    any=true;
                    var g=e.getValue();
                    for(int i=0;i<N;i++){
                        short v=(short)((pcm[2*i]&255)|(pcm[2*i+1]<<8));
                        left[i]+=(int)(v*g.left());right[i]+=(int)(v*g.right());
                    }
                }
                if(any)idle=System.nanoTime();
                if(System.nanoTime()-idle>3_000_000_000L)break;
                for(int i=0;i<N;i++){
                    int l=Math.max(-32768,Math.min(32767,left[i])),r=Math.max(-32768,Math.min(32767,right[i]));
                    out[4*i]=(byte)l;out[4*i+1]=(byte)(l>>8);out[4*i+2]=(byte)r;out[4*i+3]=(byte)(r>>8);
                }
                line.write(out,0,out.length);
            }
        }catch(Exception e){unavailable=true;}
        finally{running=false;}
    }
}
