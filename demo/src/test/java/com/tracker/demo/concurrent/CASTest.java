package com.tracker.demo.concurrent;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
/**
 * CAS
 *
 * 测试原子操作
 */
@SpringBootTest(classes = CASTest.class)
public class CASTest {


    // 伪代码：
//    while (true) {
//        int oldValue = count.get();
//        int newValue = oldValue + 1;
//
//        if (count.compareAndSet(oldValue, newValue)) {
//            return newValue;
//        }
//
//        // CAS 失败，重新读取，再次尝试
//    }
    // 这里有一个重要概念：CAS 自旋（Spin）。
    //
    //意思是：CAS 失败后，不立即放弃，而是重新读取最新值，再次尝试，直到更新成功或达到实现规定的退出条件。

    @Test
    void testCompareAndSet() {
        AtomicInteger count = new AtomicInteger(10);
        // 预期值为10，更新为20
        boolean result1 = count.compareAndSet(10, 20);
        System.out.println("第一次CAS：" + result1);
        System.out.println("当前值：" + count.get());
        // 预期值仍然为10，更新为30
        boolean result2 = count.compareAndSet(10, 30);
        System.out.println("第二次CAS：" + result2);
        System.out.println("当前值：" + count.get());
        assertTrue(result1);
        assertFalse(result2);
        assertEquals(20, count.get());
    }

    @Test
    void testConcurrentIncrement() throws InterruptedException {
        int threadCount = 10;
        int loopCount = 10000;
        AtomicInteger count = new AtomicInteger(0);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threadCount);
        // 开10个线程同时执行
        for (int i = 0; i < threadCount; i++) {
            new Thread(() -> {
                try {
                    // 暂停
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
        // 开始
        start.countDown();
        done.await();
        int expected = threadCount * loopCount;
        System.out.println("理论结果：" + expected);
        System.out.println("实际结果：" + count.get());
        assertEquals(expected, count.get());
    }


    //  ABA问题
    @Test
    void testAba() {

        AtomicInteger value = new AtomicInteger(10);

        // 线程 A 读取旧值
        int oldValue = value.get();

        System.out.println("线程 A 读取：" + oldValue);

        // 模拟线程 B 修改
        value.compareAndSet(10, 30);
        value.compareAndSet(30, 10);

        System.out.println("线程 B 修改后：" + value.get());

        // 线程 A 执行 CAS
        boolean result = value.compareAndSet(oldValue, 20);

        System.out.println("线程 A CAS 结果：" + result);
        System.out.println("最终值：" + value.get());

        assertTrue(result);
        assertEquals(20, value.get());
    }


    // 自旋
    @Test
    void testSpin() {
        AtomicInteger count = new AtomicInteger(10);
        int retryCount = 0;
        while (true) {
            int oldValue = count.get();
            int newValue = oldValue + 1;
            System.out.println("读取旧值：" + oldValue);
            // 模拟其他线程抢先修改设置为20
            if (retryCount == 0) {
                count.compareAndSet(10, 20);
            }
            boolean success = count.compareAndSet(oldValue, newValue);
            if (success) {
                System.out.println("CAS成功");
                System.out.println("最终值：" + count.get());
                break;
            }
            retryCount++;
            System.out.println("CAS失败，重新尝试");
        }
    }
}