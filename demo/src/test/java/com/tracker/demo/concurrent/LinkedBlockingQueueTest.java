package com.tracker.demo.concurrent;

/**
 *
 * LinkedBlockingQueue：基于链表实现。
 * 继承了 AbstractQueue 抽象类，实现了 BlockingQueue 接口，都支持 put()、take() 等阻塞操作。
 * 链表 + 两把 ReentrantLock + 一个原子计数器。
 *
 */
public class LinkedBlockingQueueTest {

    String md = """
            BlockingQueue<Integer> queue = new LinkedBlockingQueue<>(3);
            
            // 核心成员：
            
            private final ReentrantLock putLock = new ReentrantLock();
            
            private final ReentrantLock takeLock = new ReentrantLock();
            
            private final AtomicInteger count = new AtomicInteger(0);
            
            private final Condition notFull = putLock.newCondition();
            
            private final Condition notEmpty = takeLock.newCondition();
            
            LinkedBlockingQueue 把生产者和消费者的锁分开了。
            - putLock：主要保护入队操作。
            - takeLock：主要保护出队操作。
            - count：记录当前队列元素数量。
            LinkedBlockingQueue 默认容量非常大 Integer.MAX_VALUE
            
            
            """;

}
