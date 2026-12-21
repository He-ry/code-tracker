package com.tracker.demo.concurrent;

import org.junit.jupiter.api.Test;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 *
 * @author heruyi
 *
 * BlockingQueue 是一个支持阻塞操作的队列，主要用于实现多线程之间的数据传递和任务协作。
 *
 */
public class BlockingQueueTest {
    //创建一个容量为2的阻塞队列
    BlockingQueue<Integer> queue = new ArrayBlockingQueue<>(2);
    String md =
            """
            queue.put(3);
            
            执行过程：
            1. 生产者尝试放入 3。
            2. 发现队列已经满了。
            3. 生产者线程进入等待状态。
            4. 消费者取走一个元素。
            5. 队列出现空位，生产者被唤醒。
            6. 生产者继续放入 
            Integer value = queue.take();
            
            执行过程：
            1. 消费者尝试取数据。
            2. 发现队列为空。
            3. 消费者线程进入等待状态。
            4. 生产者放入一个元素。
            5. 消费者被唤醒。
            6. 消费者继续取出元素。
            """
            ;
    @Test
    void testProducerConsumer() throws InterruptedException {
        // 创建一个容量为 2 的阻塞队列
        BlockingQueue<Integer> queue = new ArrayBlockingQueue<>(2);
        CountDownLatch done = new CountDownLatch(2);
        // 生产者线程
        Thread producer = new Thread(() -> {
            try {
                System.out.println("生产者：准备生产数据");
                queue.put(100);
                System.out.println("生产者：放入 100");
                queue.put(200);
                System.out.println("生产者：放入 200");
                // 此时队列满了
                System.out.println("生产者：尝试放入 300");
                queue.put(300);
                System.out.println("生产者：放入 300 成功");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        });
        // 消费者线程
        Thread consumer = new Thread(() -> {
            try {
                Thread.sleep(1000);
                System.out.println("消费者：准备取数据");
                Integer value = queue.take();
                System.out.println("消费者：取出 " + value);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        });
        producer.start();
        consumer.start();
        assertTrue(done.await(5, TimeUnit.SECONDS));
        producer.join();
        consumer.join();
        assertEquals(2, queue.size());
        assertTrue(queue.contains(200));
        assertTrue(queue.contains(300));
    }


}
