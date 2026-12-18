package com.tracker.demo.concurrent;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;

/**
 * CountDownLatch
 *
 */
public class CountDownLatchTest {

    public String md =
            """
            CountDownLatch 是多线程控制的一种工具，它被称为门阀,计数器或者闭锁。
            当某项工作需要由若干项子任务并行地完成，并且只有在所有的子任务结束之后（正常结束或者异常结束），
            当前主任务才能进入下一阶段，CountDownLatch工具将是非常好用的工具，并且其所提供的操作方法还是线程安全的。
            方法	作用
            countDown()	计数减 1
            await()	等待计数变为 0
            await(time, unit)	限时等待，超时返回 false
            getCount()	获取当前计数
            """;

    @Test
    public void testCountDownLatch() throws InterruptedException {
        // 等待三个任务完成
        CountDownLatch latch = new CountDownLatch(3);
        String[] modules = {"用户模块", "商品模块", "订单模块"};
        for (String module : modules) {
            new Thread(() -> {
                try {
                    System.out.println(
                            Thread.currentThread().getName()
                                    + " 开始初始化：" + module
                    );
                    // 模拟初始化耗时
                    Thread.sleep(1000);
                    System.out.println(module + " 初始化完成");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();

                } finally {
                    // 无论任务成功还是异常退出，都递减计数
                    latch.countDown();
                }
            }).start();
        }
        System.out.println("主线程：等待所有模块初始化");
        latch.await();
        System.out.println("主线程：所有模块初始化完成，启动服务");
    }
}
