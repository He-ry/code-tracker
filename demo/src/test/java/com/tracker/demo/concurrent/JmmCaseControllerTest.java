package com.tracker.demo.concurrent;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
/*
* volatile 可以理解为给共享变量加上一个“及时通知”机制：一
* 个线程修改了变量，其他线程读取时能够看到最新值，保证可见性；
* 同时，它还能限制特定情况下的指令重排序，保证有序性。
*  此外，volatile 写操作与后续读取到该写入的 volatile 读操作之间，可以建立 happens-before（先行发生）关系
* ，因此 volatile 写之前的普通变量修改，也能对读取到该 volatile 写入的线程可见。
* 但它不保证复合操作的原子性，例如 count++ 包含读取、加一、写回三个步骤，多个线程同时执行仍然可能出现数据丢失。
* */
@SpringBootTest(classes = JmmCaseControllerTest.class)
class JmmCaseControllerTest {


    /**
     * 测试一：volatile 保证可见性
     *
     * 线程 A 修改 flag
     * 线程 B 监听 flag
     */
    @Test
    void testVolatileVisibility() throws InterruptedException {

        class SharedData {
            volatile boolean flag = false;
        }

        SharedData data = new SharedData();

        Thread t1 = new Thread(() -> {
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }

            data.flag = true;
            System.out.println("线程 A：修改 flag = true");
        });

        Thread t2 = new Thread(() -> {
            while (!data.flag) {
                Thread.yield();
            }

            System.out.println("线程 B：检测到 flag = true，退出循环");
        });

        t2.start();
        t1.start();

        t1.join();
        t2.join();
    }


    /**
     * 测试二：volatile 能保证其他普通变量的可见性
     *
     * number 不需要声明为 volatile
     */
    @Test
    void testVolatileHappensBefore() throws InterruptedException {

        class SharedData {
            int number = 0;
            volatile boolean ready = false;
        }
        SharedData data = new SharedData();
        Thread t1 = new Thread(() -> {
            data.number = 100;
            data.ready = true;

            System.out.println("线程 A：number = 100");
            System.out.println("线程 A：ready = true");
        });
        Thread t2 = new Thread(() -> {
            while (!data.ready) {
                Thread.yield();
            }
            System.out.println("线程 B：读取 number = " + data.number);
            assertEquals(100, data.number);
        });

        t1.start();
        t2.start();

        t1.join();
        t2.join();
    }


    /**
     * 测试三：volatile 不能保证 count++ 原子性
     * volatile 保证单次读写的原子性，但不保证复合操作的原子性。
     *
     * 多个线程同时执行 count++
     * 第一步：读取
     * temp = count
     * 第二步：计算
     * temp = temp + 1
     * 第三步：写回
     * count = temp
     */
    @Test
    void testVolatileNotAtomic() throws InterruptedException {
        class SharedData {
            volatile int count = 0;
        }
        SharedData data = new SharedData();
        int threadCount = 8;
        int loopCount = 100_000;
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threadCount);
        for (int i = 0; i < threadCount; i++) {
            new Thread(() -> {
                try {
                    start.await();
                    for (int j = 0; j < loopCount; j++) {
                        data.count++;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            }).start();
        }
        // 同时放行所有线程
        start.countDown();
        // 等待所有线程执行完成
        done.await();

        int expected = threadCount * loopCount;

        System.out.println("理论结果：" + expected);
        System.out.println("实际结果：" + data.count);

        // 不保证相等，通常会小于理论结果
        assertTrue(data.count <= expected);
    }


    /**
     * 测试四：volatile 写之前的普通写
     * 对读取到该 volatile 写入值的线程可见
     */
    @Test
    void testVolatileWriteBefore() throws InterruptedException {

        class SharedData {
            int number = 0;
            volatile boolean ready = false;
        }
        SharedData data = new SharedData();

        Thread t1 = new Thread(() -> {
            data.number = 200;
            data.ready = true;
        });

        Thread t2 = new Thread(() -> {
            while (!data.ready) {
                Thread.yield();
            }
            System.out.println("读取 ready = " + data.ready);
            System.out.println("读取 number = " + data.number);
            assertEquals(200, data.number);
        });
        t1.start();
        t2.start();
        t1.join();
        t2.join();
    }


    /**
     * 测试五：使用 AtomicInteger 保证自增原子性
     */
    @Test
    void testAtomicInteger() throws InterruptedException {
        AtomicInteger count = new AtomicInteger(0);
        int threadCount = 8;
        int loopCount = 100_000;
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threadCount);
        for (int i = 0; i < threadCount; i++) {
            new Thread(() -> {
                try {
                    start.await();
                    for (int j = 0; j < loopCount; j++) {
                        count.incrementAndGet();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            }).start();
        }
        start.countDown();
        done.await();
        int expected = threadCount * loopCount;
        System.out.println("理论结果：" + expected);
        System.out.println("实际结果：" + count.get());
        assertEquals(expected, count.get());
    }



}