package com.tracker.demo.concurrent;

import org.junit.jupiter.api.Test;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 *
 * ArrayBlockingQueue：基于数组实现。
 * 实现了 BlockingQueue 接口，都支持 put()、take() 等阻塞操作。
 * 数组 + 一把 ReentrantLock + 两个 Condition。
 *
 */
public class ArrayBlockingQueueTest {

    // 创建一个容量为 3 的 ArrayBlockingQueue
    BlockingQueue<Integer> queue = new ArrayBlockingQueue<>(3);

    String md  =
            """
            BlockingQueue<Integer> queue = new ArrayBlockingQueue<>(3);
            
            final Object[] items;
            // 保证多个线程操作队列时的线程安全
            final ReentrantLock lock = new ReentrantLock();
            // 	队列为空时，消费者等待的条件
            final Condition notEmpty = lock.newCondition();
            // 	队列满时，生产者等待的条件
            final Condition notFull = lock.newCondition();
            // 内部逻辑可以简化成：
            lock.lock();
            
            try {
                while (队列已满) {
                    notFull.await();
                }
            
                // 把数据放入数组
                enqueue(400);
            
                // 通知可能正在等待的消费者
                notEmpty.signal();
            
            } finally {
                lock.unlock();
            }
            """
            ;

    @Test
    void testProducerConsumer() throws Exception {
        // 队列最多存放 3 个任务
        BlockingQueue<Integer> queue = new ArrayBlockingQueue<>(3);
        // 两个生产者，每人生产 5 个任务
        int producerCount = 2;
        int taskCountPerProducer = 5;
        ExecutorService producers = Executors.newFixedThreadPool(producerCount);
        ExecutorService consumers = Executors.newFixedThreadPool(2);
        AtomicInteger consumedCount = new AtomicInteger(0);
        CountDownLatch consumerDone = new CountDownLatch(2);
        // 消费者
        for (int i = 0; i < 2; i++) {
            int consumerId = i;
            consumers.submit(() -> {
                try {
                    while (true) {
                        // 拿不到任务会阻塞
                        Integer task = queue.take();
                        // -1 表示结束信号
                        if (task == -1) {
                            break;
                        }
                        System.out.println(
                                "消费者 " + consumerId +
                                        " 处理任务：" + task
                        );
                        consumedCount.incrementAndGet();
                        Thread.sleep(100);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    consumerDone.countDown();
                }
            });
        }

        // 生产者
        try {
            for (int i = 0; i < producerCount; i++) {
                int producerId = i;
                producers.submit(() -> {
                    try {
                        for (int j = 0; j < taskCountPerProducer; j++) {
                            int task = producerId * 100 + j;
                            queue.put(task);

                            System.out.println(
                                    "生产者 " + producerId +
                                            " 生产任务：" + task
                            );
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
        } finally {
            producers.shutdown();
        }
        // 等待生产者全部完成,这个方法检测到所有任务完成，或者超时返回boolean
        assertTrue(producers.awaitTermination(10, TimeUnit.SECONDS));
        // 放入两个结束信号，让两个消费者退出
        queue.put(-1);
        queue.put(-1);
        // 等待消费者结束
        assertTrue(consumerDone.await(10, TimeUnit.SECONDS));
        consumers.shutdown();
        assertTrue(consumers.awaitTermination(5, TimeUnit.SECONDS));
        // 总共生产了 10 个任务
        assertEquals(10, consumedCount.get());
    }


    String  md2 =
            """
            ArrayBlockingQueue 为例 简化后的take 源码为下：
            public E take() throws InterruptedException {
                // 获取锁
                lock.lockInterruptibly();
                try {
                    // 判断队列是否为空
                    while (count == 0) {
                        // 为空直接进入等待队列 释放锁 进入Condition队列 消费者线程等待被唤醒，等待生产者获取锁放入数据通知消费者：notEmpty.signal();
                        notEmpty.await();
                    }
                    return dequeue();
                } finally {
                    lock.unlock();
                }
            }
            消费者等待与唤醒过程
            1. 消费者 A
               执行 notEmpty.await()，释放锁，进入 Condition 等待队列。
            2. 生产者 B
               获取锁，将 100 放入队列。
            3. 生产者 B
               执行 notEmpty.signal()，将消费者 A 对应的等待节点转移到 AQS 同步队列。
            4. 生产者 B
               执行 unlock()，释放锁。
            5. 消费者 A
               重新竞争锁，获得锁后从 await() 返回。
            6. 消费者 A
               再次检查队列是否为空，确认有数据后执行出队。
            """
            ;


}
