package com.tracker.demo.concurrent;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * CyclicBarrier
 *
 */
public class CyclicBarrierTest {


    CyclicBarrier barrier = new CyclicBarrier(3);

    public String md  =
            """
             CyclicBarrier barrier = new CyclicBarrier(3);
            需要 3 个线程到达屏障，屏障才会打开。
            
            最常用的方法：
            方法	作用
            await()	当前线程到达屏障并等待
            getParties()	获取参与线程数
            getNumberWaiting()	获取当前正在等待的线程数
            reset()	重置屏障
            
    
            private final int parties; 总共需要多少个线程到达屏障。
            private int count; 当前有多少个线程到达屏障。
            
            """;

    @Test
    void testCyclicBarrier() throws Exception {

        // 需要三个线程全部到达屏障
        CyclicBarrier barrier = new CyclicBarrier(3);
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            for (int i = 1; i <= 3; i++) {
                final int taskId = i;
                pool.submit(() -> {
                    try {
                        System.out.println(
                                "线程 " + taskId + " 开始执行任务"
                        );
                        Thread.sleep(taskId * 1000L);
                        System.out.println(
                                "线程 " + taskId + " 任务完成，等待其他线程"
                        );
                        barrier.await();
                        System.out.println(
                                "线程 " + taskId + " 通过屏障，继续执行"
                        );
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                });
            }
        } finally {
            pool.shutdown();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }
}
