package com.tracker.demo.concurrent;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * synchronized
 *
 * 测试 synchronized
 * 比较：
 * 对比	自旋等待	重量级阻塞
 * 等待方式	循环尝试获取锁	线程挂起等待
 * CPU 消耗	较高	等待期间较低
 * 上下文切换	通常较少	可能发生
 * 适合场景	临界区很短	临界区较长
 * 主要问题	浪费 CPU	挂起、唤醒和调度开销
 * java对象在内存中的结构：
 * 以 HotSpot JVM 为例，一个普通对象通常可以抽象为三个部分：
 * Java 对象内存布局
 * 对象头（Object Header）
 * JVM 管理
 *
 * - Mark Word：锁状态、哈希码、GC 年龄等信息
 * - Klass Pointer：指向类元数据的指针
 *
 * 实例数据（Instance Data）
 * 业务数据
 *
 * - age
 * - name
 * - 其他成员变量
 *
 * 对齐填充（Padding）
 * 内存布局
 *
 * 为满足对象内存对齐要求而添加的填充字节。
 *-------------------------------------------
 * 轻量级锁
 * CAS
 * 尝试原子获取锁，尽量避免线程阻塞。
 *
 * * 重量级锁
 *  * Monitor
 *  * 管理锁竞争、等待和唤醒，竞争激烈时可能发生线程阻塞。
 *
 synchronized 在 JDK 8、JDK 17、JDK 21 中的具体锁实现存在差异。之前提到的偏向锁属于旧版本实现，现代版本学习时不能直接套用旧版锁升级流程。
 */
@SpringBootTest(classes = SynchronizedTest.class)
public class SynchronizedTest {

    private static int count = 0;
    public static synchronized void increment() {
        count++;
    }

    public static void main(String[] args) throws InterruptedException {

        Thread t1 = new Thread(() -> {
            for (int i = 0; i < 10000; i++) {
                increment();
            }
        });

        Thread t2 = new Thread(() -> {
            for (int i = 0; i < 10000; i++) {
                increment();
            }
        });

        t1.start();
        t2.start();

        t1.join();
        t2.join();

        System.out.println(count);
    }


    // 锁不同对象可以并发执行
    @Test
    void testDifferentLocks() throws InterruptedException {

        Object lock1 = new Object();
        Object lock2 = new Object();

        Thread t1 = new Thread(() -> {
            synchronized (lock1) {
                System.out.println("线程1获得锁");
                sleep(2000);
                System.out.println("线程1释放锁");
            }
        });

        Thread t2 = new Thread(() -> {
            synchronized (lock2) {
                System.out.println("线程2获得锁");
                sleep(2000);
                System.out.println("线程2释放锁");
            }
        });

        t1.start();
        t2.start();

        t1.join();
        t2.join();
    }

    // 锁相同对象不能并发执行
    // - synchronized(this)：锁当前实例对象。
    //- synchronized(obj)：锁 obj 指向的对象。
    //- 如果 obj == this，实际上使用的是同一把锁，线程之间会互斥。
    //- 如果 obj != this，则是不同的锁，不会因为这两个同步代码块而互斥。
    // Thread.sleep()不会释放锁
    // synchronized 的互斥范围由锁对象决定：
    //- 线程 A 持有 lock1，线程 B 申请 lock2。
    //- 因为 lock1 != lock2，B 不需要等待 A 释放锁。
    //- 两个线程可以同时执行各自的同步代码块。
    @Test
    void testSameLock() throws InterruptedException {

        // 两个线程共享同一个锁对象
        Object lock = new Object();

        Thread t1 = new Thread(() -> {
            synchronized (lock) {
                System.out.println("线程1获得锁");
                sleep(2000);
                System.out.println("线程1释放锁");
            }
        });
        Thread t2 = new Thread(() -> {
            synchronized (lock) {
                System.out.println("线程2获得锁");
                sleep(2000);
                System.out.println("线程2释放锁");
            }
        });
        t1.start();
        t2.start();

        t1.join();
        t2.join();
    }

    // wait() 会释放锁，notify() 会唤醒一个等待的线程，notifyAll() 会唤醒所有等待的线程
    @Test
    void testWaitReleaseLock() throws InterruptedException {

        Object lock = new Object();

        Thread t1 = new Thread(() -> {
            synchronized (lock) {
                try {
                    System.out.println("线程1：获得锁");

                    System.out.println("线程1：执行 wait()");
                    lock.wait();

                    System.out.println("线程1：被唤醒，重新获得锁");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        });

        Thread t2 = new Thread(() -> {
            synchronized (lock) {
                System.out.println("线程2：获得锁");

                System.out.println("线程2：执行 notify()");
                lock.notify();

                System.out.println("线程2：执行完成");
            }
        });

        t1.start();

        Thread.sleep(500);

        t2.start();

        t1.join();
        t2.join();
    }


    private void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }


}
