package com.tracker.demo.concurrent;

import org.junit.jupiter.api.Test;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Semaphore
 * Semaphore 是 JDK 1.5 引入的并发工具类。
 * Semaphore 可以控制同时访问的线程数量，通过 acquire() 获取一个许可，如果没有就等待，
 * 通过 release() 释放许可。
 * Semaphore 主要用于控制同时访问的线程数量，比如：
 * - 线程池
 * - 数据库连接池
 * - 文件写操作
 * - 缓存
 * - 线程间通信
 * */
public class SemaphoreTest {

    public String md =
            """
            acquire()	获取一个许可证，没有可用许可证就等待
            release()	释放一个许可证, 最后必须释放 如果程序异常不释放就会导致永久占用
            availablePermits()	查看当前可用许可证数量
            """;

    // 创建 Semaphore 对象，最多允许 3 个线程同时访问 默认非公平模式
    Semaphore semaphore = new Semaphore(3);

    // 公平模式
    Semaphore semaphore2 = new Semaphore(3, true);

    @Test
    void testSemaphore() throws Exception {
        // 最多允许 3 个线程同时执行
        Semaphore semaphore = new Semaphore(3);
        // 当前正在执行的任务数量
        AtomicInteger activeCount = new AtomicInteger(0);
        // 记录最大并发数
        AtomicInteger maxActiveCount = new AtomicInteger(0);
        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch latch = new CountDownLatch(10);
        try {
            for (int i = 1; i <= 10; i++) {
                final int taskId = i;
                pool.submit(() -> {
                    try {
                        // 获取许可证
                        semaphore.acquire();
                        try {
                            int current = activeCount.incrementAndGet();
                            maxActiveCount.accumulateAndGet(
                                    current, Math::max
                            );
                            System.out.println(
                                    "任务 " + taskId +
                                            " 开始执行，当前并发数：" + current
                            );
                            Thread.sleep(1000);
                        } finally {
                            activeCount.decrementAndGet();
                            // 归还许可证
                            semaphore.release();
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        latch.countDown();
                    }
                });
            }
            assertTrue(latch.await(15, TimeUnit.SECONDS));
            System.out.println(
                    "最大并发数：" + maxActiveCount.get()
            );
            assertTrue(maxActiveCount.get() <= 3);
        } finally {
            pool.shutdownNow();
        }
    }


}
