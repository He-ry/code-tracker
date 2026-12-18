package com.tracker.demo.concurrent;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.locks.ReentrantLock;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * ReentrantLock
 *
 * 测试重入锁
 */
@SpringBootTest(classes = ReentrantLockTest.class)
public class ReentrantLockTest {

    public String md =
            """
            synchronized 可以保证同一时刻只有一个线程执行 increment()，解决线程安全问题。
            但是，实际开发中还会遇到一些更复杂的需求：
            - 获取锁时，能不能设置超时时间？
            - 获取锁时，能不能响应线程中断？
            - 能不能尝试获取锁，获取不到就执行其他逻辑？
            - 能不能实现公平锁？
            - 能不能让多个条件队列分别等待？
            对比项	synchronized	ReentrantLock
            锁类型	JVM 内置锁	JUC 显式锁
            获取锁	自动	手动调用 lock()
            释放锁	自动	手动调用 unlock()
            可重入	支持	支持
            公平锁	不保证公平性	支持公平/非公平模式
            尝试获取锁	不直接支持	tryLock()
            超时获取	不直接支持	tryLock(timeout)
            响应中断获取锁	不直接支持	lockInterruptibly()
            条件变量	wait/notify	Condition
            
            公平锁与非公平锁：
            公平锁：按照线程的提交顺序获取锁，先提交的线程先获取锁。
            非公平锁：不保证线程的提交顺序，有可能获取锁的线程不是提交顺序上的第一个线程。
            ReentrantLock 可以通过构造函数来设置是否公平锁。：ReentrantLock lock = new ReentrantLock(true);
            
        }
            """;

    private int count = 0;

    private final ReentrantLock lock = new ReentrantLock();

    @Test
    void testConcurrentIncrement() throws InterruptedException {
        int threadCount = 10;
        int loopCount = 10000;
        CountDownLatch latch = new CountDownLatch(threadCount);
        for (int i = 0; i < threadCount; i++) {
            new Thread(() -> {
                for (int j = 0; j < loopCount; j++) {
                    lock.lock();
                    try {
                        count++;
                    } finally {
                        lock.unlock();
                    }
                }
                latch.countDown();

            }).start();
        }
        latch.await();
        System.out.println("最终结果：" + count);
        assertEquals(100000, count);
    }
    // 运行自己多次获取锁 不会阻塞住 但是有一个持有计数（Hold Count） 只有持有计数归零，锁才真正释放，其他线程才能获取锁。
    // 获取几次就要释放几次
    @Test
    void testReentrant() {
        ReentrantLock lock = new ReentrantLock();
        lock.lock();
        try {
            System.out.println("第一次获取锁");
            lock.lock();
            try {
                System.out.println("第二次获取锁");
            } finally {
                lock.unlock();
            }
        } finally {
            lock.unlock();
        }
        System.out.println("锁全部释放");
    }

    // 公平锁: 线程获取锁的顺序按照线程的提交顺序，先提交的线程先获取锁。
    @Test
    void testFairLock() throws InterruptedException {
        ReentrantLock lock = new ReentrantLock(true);
        Thread t1 = new Thread(() -> execute(lock), "线程A");
        Thread t2 = new Thread(() -> execute(lock), "线程B");
        Thread t3 = new Thread(() -> execute(lock), "线程C");
        t1.start();
        Thread.sleep(100);
        t2.start();
        Thread.sleep(100);
        t3.start();
        t1.join();
        t2.join();
        t3.join();
    }

    private void execute(ReentrantLock lock) {
        lock.lock();
        try {
            System.out.println(
                    Thread.currentThread().getName() + " 获取锁"
            );
            Thread.sleep(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            lock.unlock();
        }
    }
    String md2 =
            """
            lock()  一直阻塞直到获取成功
            tryLock()  尝试获取锁 获取成功返回true，获取失败返回false
            tryLock(timeout) 超时等待 尝试获取锁，获取成功返回true，获取失败返回false，获取锁超时返回false
            lockInterruptibly() 可中断地等待锁
            方法	获取失败后的行为	可响应中断
            lock()	一直等待	否
            tryLock()	立即返回 false	不等待，因此无此问题
            tryLock(timeout)	限时等待	是
            lockInterruptibly()	一直等待，直到获取锁或被中断	是
            
            
            计数器 CountDownLatch 主要为了控制线程执行时机
            方法	作用
            locked.await()	当前线程等待，直到计数变成 0
            locked.countDown()	将计数减 1，减到 0 后唤醒等待线程
    
            """;

    @Test
    void testTryLock() throws InterruptedException {
        ReentrantLock lock = new ReentrantLock();
        // 线程计数器，主要是为了 控制线程的执行时机
        CountDownLatch latch = new CountDownLatch(1);
        Thread t1 = new Thread(() -> {
            lock.lock();
            try {
                System.out.println("线程A获得锁");
                latch.countDown();
                Thread.sleep(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                lock.unlock();
                System.out.println("线程A释放锁");
            }
        });
        t1.start();
        latch.await();
        Thread t2 = new Thread(() -> {
            boolean success = lock.tryLock();
            if (success) {
                try {
                    System.out.println("线程B获得锁");
                } finally {
                    lock.unlock();
                }
            } else {
                System.out.println("线程B获取锁失败，不再等待");
            }
        });
        t2.start();
        t1.join();
        t2.join();
    }

}
