package ro.cobrabm.fexdroid;

import java.util.*;
import java.util.concurrent.*;

final class UsbQueueTest {
    static int[] state(int buttons,int y,int lt) {
        return new int[]{buttons,128,y,128,128,lt,0};
    }

    static void signals() {
        Queue<Runnable> jobs=new ArrayDeque<>();
        List<int[]> read=new ArrayList<>();
        WiredXbox.InputQueue q=new WiredXbox.InputQueue(jobs::add,read::add);
        int[] sample=state(0,128,0);
        q.offer(sample);
        sample[0]=4096; q.offer(sample);
        sample[0]=0; q.offer(sample);
        q.offer(null);
        sample[2]=16; q.offer(sample);
        sample[2]=18; q.offer(sample);
        sample[2]=128; q.offer(sample);
        sample[2]=218; q.offer(sample);
        sample[2]=128; q.offer(sample);
        for (int t:new int[]{4,9,30,31,45,0}) { sample[5]=t; q.offer(sample); }
        sample[0]=8192; sample[5]=250;
        assert jobs.size()==1;
        jobs.remove().run();
        assert jobs.size()==1 && read.size()==8;
        jobs.remove().run();
        assert jobs.isEmpty() && read.size()==12;
        assert read.get(0)[0]==0 && read.get(1)[0]==4096 && read.get(2)[0]==0 && read.get(3)==null;
        assert read.get(4)[2]==18 && read.get(5)[2]==128 && read.get(6)[2]==218 && read.get(7)[2]==128;
        assert read.get(8)[5]==4 && read.get(9)[5]==30 && read.get(10)[5]==45 && read.get(11)[5]==0;
        read.clear();
        for (int i=0;i<5000;i++) q.offer(state((i&1)==0?4096:0,128,0));
        assert jobs.size()==1;
        while (!jobs.isEmpty()) {
            assert jobs.size()==1;
            jobs.remove().run();
        }
        assert read.size()==WiredXbox.InputQueue.CAPACITY && read.get(read.size()-1)[0]==0;
        read.clear();
        q.offer(state(8192,128,0));
        q.stop();
        q.offer(state(4096,128,0));
        jobs.remove().run();
        assert read.isEmpty() && jobs.isEmpty();
        System.out.println("PASS: button, guide, picker, triggers, bounded backlog, final release and disconnect");
    }

    static void concurrent() throws Exception {
        BlockingQueue<Runnable> jobs=new LinkedBlockingQueue<>();
        List<Integer> delivered=new ArrayList<>();
        WiredXbox.InputQueue q=new WiredXbox.InputQueue(jobs::add,s -> {
            assert (s[1]^s[3])==255;
            delivered.add(s[0]);
        });
        Thread writer=new Thread(() -> {
            int[] s=state(0,128,0);
            for (int i=0;i<500000;i++) {
                s[0]=i%2==0?4096:0;
                s[1]=i&255; s[3]=255-s[1];
                q.offer(s);
            }
            s[0]=8192; q.offer(s);
        });
        writer.start();
        while (writer.isAlive() || !jobs.isEmpty()) {
            Runnable next=jobs.poll(50,TimeUnit.MILLISECONDS);
            if (next!=null) next.run();
            assert jobs.size()<=1;
        }
        writer.join();
        assert !delivered.isEmpty() && delivered.get(delivered.size()-1)==8192;
        System.out.println("PASS: consumer kept up or coalesced, final state delivered after 500001 racing submissions");
    }
    public static void main(String[] args) throws Exception {
        signals(); concurrent();
    }
}
