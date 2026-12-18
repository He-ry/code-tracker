package com.tracker.demo.concurrent;

import org.junit.jupiter.api.Test;

/*
* Monitor 监视器
概念	     含义
Owner	当前持有锁的线程
EntryList	等待获取锁的线程
WaitSet	调用 wait() 后等待通知的线程

*
*
* synchronized修饰的方法或代码块，当该方法或代码块执行时，该线程持有该对象的锁。
* 当该线程执行完毕时，该线程会释放该对象的锁。
* synchronized修饰的方法或代码块，如果该线程执行过程中抛出异常，则该线程会释放该对象的锁。
* synchronized修饰的方法或代码块，如果该线程执行过程中调用了wait()、sleep()、join()方法，则该线程会释放该对象的锁。
*
* */
public class MonitorTest {

    private final Object lock = new Object();
    @Test
    void testExceptionReleaseLock() throws InterruptedException {

        Thread t1 = new Thread(() -> {
            synchronized (lock) {
                System.out.println("线程1：获得锁");

                throw new RuntimeException("模拟异常");
            }
        });

        Thread t2 = new Thread(() -> {
            synchronized (lock) {
                System.out.println("线程2：获得锁");
            }
        });

        t1.start();
        Thread.sleep(500);
        t2.start();

        t1.join();
        t2.join();
    }
    // 伪代码  A持有锁 BC 进入等待队列EntryList  但是synchronized 不保证公平性 A执行完可能B、C执行任意一个执行
//    Object lock = new Object();
//
//    Thread A:
//    synchronized (lock) {
//        Thread.sleep(10000);
//    }
//
//    Thread B:
//    synchronized (lock) {
//        System.out.println("B执行");
//    }
//
//    Thread C:
//    synchronized (lock) {
//        System.out.println("C执行");
//    }
//



}
