package com.tracker.demo.concurrent;

import org.junit.jupiter.api.Test;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 *
 * ConcurrentHashMap：基于 Segment + HashEntry 实现。
 * 继承了 AbstractMap 抽象类，实现了 Map 接口。
 *ConcurrentHashMap 是 Java 提供的线程安全 Map 实现。
 *
 */
public class ConcurrentHashMapTest {

    String md = """
            ConcurrentHashMap 的底层结构:
            JDK 7 使用：
            - Segment：分段锁。
            - HashEntry：存储键值对。
            - 每个 Segment 内部维护一个 HashEntry 数组。
            
            JDK 8 取消了 Segment，底层结构变成：
            数组 + 链表 + 红黑树 + CAS + synchronized
            
            结构      	作用
            Node 数组	根据 Hash 定位数据位置
            链表	        解决 Hash 冲突
            红黑树	    链表较长时优化查询效率
            
            假设两个线程同时操作不同的数组位置
            ConcurrentHashMap 可以让这两个线程并发执行，不需要整个 Map 使用同一把大锁。
            如果两个线程同时修改同一个数组位置，就需要进行协调。
            
            JDK 8 的核心策略是：
            1. 如果数组位置为空，优先使用 CAS 插入。
            2. 如果数组位置不为空，通过 synchronized 锁住对应桶的头节点，协调该桶的修改。
            3. 不同桶之间通常可以并发操作。
            """;

    String md1 = """
            ConcurrentHashMap.put() 的执行流程。
            ConcurrentHashMap 插入数据时，优先使用 CAS；如果目标桶已经有数据，则使用 synchronized 锁住对应桶，完成插入。
            
            """;


    @Test
    void testConcurrentPut() throws InterruptedException {

        ConcurrentHashMap<String, Integer> map =
                new ConcurrentHashMap<>();

        // 两个线程同时开始
        CountDownLatch start = new CountDownLatch(1);

        // 等待两个线程完成
        CountDownLatch done = new CountDownLatch(2);

        Thread threadA = new Thread(() -> {
            try {
                start.await();

                map.put("Java", 100);

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        });

        Thread threadB = new Thread(() -> {
            try {
                start.await();

                map.put("Python", 200);

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        });

        threadA.start();
        threadB.start();

        // 同时释放两个线程,保证两个线程同时执行
        start.countDown();

        assertTrue(done.await(5,
                java.util.concurrent.TimeUnit.SECONDS));

        assertEquals(2, map.size());
        assertEquals(100, map.get("Java"));
        assertEquals(200, map.get("Python"));
    }

}
