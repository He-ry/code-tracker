package com.tracker.demo.concurrent;

import org.junit.jupiter.api.Test;

import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.assertThrows;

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


    @Test
    void testTimeout() throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(2);
        Thread threadA = new Thread(() -> {
            try {
                System.out.println("A：到达屏障，开始等待");
                barrier.await(2, TimeUnit.SECONDS);
                System.out.println("A：通过屏障");
            } catch (TimeoutException e) {
                System.out.println("A：等待超时");
            } catch (BrokenBarrierException e) {
                System.out.println("A：屏障已经损坏");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        Thread threadB = new Thread(() -> {
            try {
                Thread.sleep(3000);
                System.out.println("B：准备到达屏障");
                barrier.await();
            } catch (Exception e) {
                System.out.println("B：" + e.getClass().getSimpleName());
            }
        });
        threadA.start();
        threadB.start();
        threadA.join();
        threadB.join();
        System.out.println("屏障是否损坏：" + barrier.isBroken());
    }




    @Test
    void testReset() throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(2);
        // 第一轮：主动制造超时
        assertThrows(
                TimeoutException.class,
                () -> barrier.await(100, TimeUnit.MILLISECONDS)
        );
        System.out.println("第一轮：屏障是否损坏 = "
                + barrier.isBroken());
        // 重置屏障
        barrier.reset();
        System.out.println("重置后：屏障是否损坏 = "
                + barrier.isBroken());
        // 第二轮：两个线程重新参与
        Thread threadA = new Thread(() -> {
            try {
                barrier.await();
                System.out.println("A：第二轮通过屏障");
            } catch (Exception e) {
                e.printStackTrace();
            }
        });
        Thread threadB = new Thread(() -> {
            try {
                barrier.await();
                System.out.println("B：第二轮通过屏障");
            } catch (Exception e) {
                e.printStackTrace();
            }
        });
        threadA.start();
        threadB.start();
        threadA.join();
        threadB.join();
    }
}
