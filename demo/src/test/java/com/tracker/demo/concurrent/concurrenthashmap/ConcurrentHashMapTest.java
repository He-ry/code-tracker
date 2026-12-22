package com.tracker.demo.concurrent.concurrenthashmap;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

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

    String md3 = """
            ConcurrentHashMap 扩容机制
            假设 ConcurrentHashMap 底层数组容量为 8：随着元素越来越多，不同 key 可能计算出相同的索引。
            链表可能越来越长，查询时需要遍历更多节点，影响性能。
            通常 HashMap 和 ConcurrentHashMap 都会使用负载因子（Load Factor）来控制扩容。
            - 数组容量：8
            - 负载因子：0.75
            - 扩容阈值：8 × 0.75 = 6
            核心就是三个动作：
            1. 创建一个容量更大的新数组。
            2. 将旧数组中的数据迁移到新数组。
            3. 让后续操作使用新数组。
            扩容时，不需要一个线程独自搬运所有数据，多个线程可以协助迁移。
            旧数组中的一个桶，扩容后最多拆分到两个位置。
            JDK 8 ConcurrentHashMap 扩容的核心优化之一。
            先检查一下：
            假设旧数组容量是 16，某个桶的旧索引是 5。
            扩容到 32 后，这个桶中的节点可能被迁移到哪两个索引？
            A. 5 和 10
            B. 5 和 21
            C. 5 和 32
            B : 正确答案 因为：迁移到原索引 + 旧容量 或   迁移到原索引
             - 旧容量：16
             - 新容量：32
             - 旧索引：5
             - 新索引只可能是 5 或 5 + 16 = 21
            ConcurrentHashMap 使用类似下面的方式计算数组索引
            index = (n - 1) & hash;
            - n 是数组容量。
            - hash 是经过扰动处理的哈希值。
            数组容量翻倍时，旧桶里的每个元素用 hash & oldCap 看多出来的那一位——是 0 就留原桶号，
            是 1 就去"原桶号 + 旧容量"。比如容量从 16 变 32，原来都在桶 5 的 A、B、C、D，低 4 位都是
             0101（所以当初都进了桶 5），但第 5 位不同：A、C 第 5 位是 0，扩容后留在桶 5；B、D 第 5 位是 1，
             搬到桶 5+16=21。多个线程分段同时搬不同的桶
             ，搬完的桶插一个 ForwardingNode 标记"已搬走、去新数组找"，最后一个人把数组指针切到新数组，扩容结束。
            if ((e.hash & n) == 0) {
                // 放到原索引
                // 低位链表
                ln = e;
            } else {
                // 放到原索引 + 旧容量
                // 高位链表
                hn = e;
            }
            迁移完成后，旧数组数据会发生什么？
            旧数组 table[5]
                   |
                   v
            ForwardingNode
                   |
                   | 指向新数组
                   v
            新数组 table[5]、table[21]
            
            
            """;

    String md4 =
            """
            ForwardingNode: 是一个特殊的 Node 节点，不存储普通业务数据，而是持有新数组的引用。
            """;

    String md5 = """
            sizeCtrl
            ConcurrentHashMap<String, Integer> map = new ConcurrentHashMap<>(8);
            sizeCtl = -1 // 当前有线程正在初始化数组。
            
            """;

    @Test
    void testSizeCtl() throws Exception {
        ConcurrentHashMap<String, Integer> map =
                new ConcurrentHashMap<>(8);
        Field field = ConcurrentHashMap.class.getDeclaredField("sizeCtl");
        field.setAccessible(true);
        // 构造对象后，数组还没有初始化
        System.out.println("初始化前 sizeCtl = "
                + field.getInt(map));
        // 第一次 put 会触发数组初始化
        map.put("Java", 100);
        System.out.println("初始化后 sizeCtl = "
                + field.getInt(map));
        assertEquals(100, map.get("Java"));
    }

    @Test
    void testInitialCapacity() throws Exception {
        Field field = ConcurrentHashMap.class
                .getDeclaredField("sizeCtl");
        field.setAccessible(true);
        int[] capacities = {1, 2, 3, 4, 5, 8, 10, 16, 20};
        for (int capacity : capacities) {
            ConcurrentHashMap<String, Integer> map =
                    new ConcurrentHashMap<>(capacity);
            int sizeCtl = field.getInt(map);
            System.out.printf(
                    "传入容量：%2d，初始化数组长度：%2d%n",
                    capacity,
                    sizeCtl
            );
        }
    }

    @Test
    void testConcurrentPut1() throws Exception {
        ConcurrentHashMap<String, Integer> map =
                new ConcurrentHashMap<>();
        int threadCount = 100;
        ExecutorService executor =
                Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch finishLatch = new CountDownLatch(threadCount);
        try {
            for (int i = 0; i < threadCount; i++) {
                int index = i;
                executor.submit(() -> {
                    try {
                        startLatch.await();
                        map.put("key-" + index, index);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        finishLatch.countDown();
                    }
                });
            }
            // 让所有线程同时开始
            startLatch.countDown();
            // 等待所有线程完成
            finishLatch.await();
            System.out.println("Map size: " + map.size());
            assertEquals(100, map.size());
        } finally {
            executor.shutdown();
        }
    }

    String md6 = """
            ConcurrentHashMap 到底是如何存储 Key-Value 的？为什么它既能使用链表，又能使用红黑树？
            Node 数组 + 链表 + 红黑树
            
            
            """;
}
