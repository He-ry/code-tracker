package com.tracker.demo.concurrent;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.locks.LockSupport;

public class AQSTest {

    public String md  =
            """
            AQS（AbstractQueuedSynchronizer，抽象队列同步器）
            AQS 是 JDK 提供的一个并发同步框架。
            它主要解决一个问题：
            多个线程同时竞争一个共享资源时，如何管理线程的获取、等待、排队和唤醒？
            1、state：同步状态 0:当前没有线程持有锁 1:	锁被某个线程持有一次 2:	同一个线程重入锁两次 3:	同一个线程重入锁三次
            2、同步队列：管理等待线程的队列 线程获取锁失败时，会进入同步队列
            3、CAS：竞争同步状态 多个线程同时尝试获取锁时，需要通过 CAS 原子操作竞争 state。
           
            核心概念	解决的问题
            state	当前同步资源是什么状态
            同步队列	获取资源失败的线程如何等待
            CAS	多个线程如何原子地竞争资源
            
            Condition 是 ReentrantLock 提供的条件等待机制。
            
            核心 API：
            方法	作用
            await()	当前线程等待，并释放当前持有的锁
            signal()	唤醒一个等待线程
            signalAll()	唤醒所有等待线程
            ReentrantLock lock = new ReentrantLock();
            
            Condition condition = lock.newCondition();
            1. 线程 D 持有锁，调用 condition.await()。
            2. D 释放锁，进入 Condition 条件队列。
            3. 线程 E 获取锁，调用 condition.signal()。
            4. D 从条件队列转移到 AQS 同步队列。
            5. E 释放锁后，D 重新竞争锁。
            6. D 获取锁成功后，await() 才返回。
            
            
            """;
    // 使用代码观察：LockSupport.park() 和 LockSupport.unpark()
    @Test
    public void testParkAndUnpark() throws InterruptedException {
        CountDownLatch parked = new CountDownLatch(1);
        Thread threadB = new Thread(() -> {
            System.out.println("B：准备进入 park");
            parked.countDown();
            LockSupport.park();
            System.out.println("B：被唤醒，继续执行");
        });
        threadB.start();
        // 确保 B 已经执行到 park 之前
        parked.await();
        // 仅用于观察演示，确保 B 有机会执行 park
        Thread.sleep(500);
        System.out.println("A：执行 unpark");
        LockSupport.unpark(threadB);
        threadB.join();
    }


}
