package com.tracker.demo.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 线程池配置类（学习用）。
 *
 * ===== 七大核心参数 =====
 * 1. corePoolSize    核心线程数：默认常驻不回收（除非 allowCoreThreadTimeOut(true)）
 * 2. maximumPoolSize 最大线程数：注意！队列满了才会创建"非核心线程"，不是先扩线程再排队
 * 3. keepAliveTime   非核心线程的空闲存活时间，超时回收
 * 4. unit            keepAliveTime 的单位
 * 5. workQueue       任务队列，重点看容量：
 *      - ArrayBlockingQueue(n)   有界数组队列（推荐）：满了才触发"扩容->拒绝"
 *      - LinkedBlockingQueue()   默认无界（Integer.MAX_VALUE）：队列永远不满，max 形同虚设，可能 OOM
 *      - SynchronousQueue        零容量：不排队，没空闲线程直接走"扩容->拒绝"（newCachedThreadPool 的做法）
 * 6. threadFactory   线程工厂：务必自定义命名，出问题看线程 dump 时能一眼定位是哪个池子的线程
 * 7. handler         拒绝策略（线程数=max 且队列满时触发）：
 *      - AbortPolicy（默认）     抛 RejectedExecutionException，调用方自己兜底
 *      - CallerRunsPolicy        提交线程自己执行：天然反压降速，但会阻塞调用方
 *      - DiscardPolicy           静默丢弃（最危险，丢数据无感知）
 *      - DiscardOldestPolicy     丢队列头（最老）的任务，重试提交
 *
 * ===== 参数怎么定（经验公式，最终以压测为准）=====
 * - CPU 密集型（计算、序列化）：core = N + 1（N = CPU 核数），多了只会增加上下文切换
 * - IO 密集型（RPC、DB、HTTP 调用）：core = N * (1 + 等待时间/计算时间)，没有数据就 2N 起步
 * - 队列：一定要有界！容量 = 峰值QPS * 可容忍的排队延迟
 *
 * ===== 提交任务的执行流程 =====
 * 核心线程没满 -> 建核心线程执行
 * 核心满了     -> 进队列排队
 * 队列也满了   -> 建非核心线程（直到 max）
 * 到 max 且队列满 -> 执行拒绝策略
 *
 * ===== 为什么不用 Executors =====
 * newFixedThreadPool：LinkedBlockingQueue 无界 -> 任务堆积 OOM
 * newCachedThreadPool：最大线程数 Integer.MAX_VALUE -> 线程爆炸 OOM
 * 阿里 Java 开发规约强制要求手动 new ThreadPoolExecutor。
 *
 *
 * 发生的事情	     实际行为
 * 核心线程数满	新任务尝试进入队列
 * 队列满	新提交的任务触发非核心线程创建
 * 创建非核心线程	直接执行触发扩容的新任务
 * 线程执行完任务	可以继续从队列获取任务
 * 非核心线程空闲超过 60 秒	可以被回收
 * 线程数达到最大值且队列满	触发拒绝策略
 */
@Configuration
public class DemoThreadPoolConfig {

    private static final int CPU_COUNT = Runtime.getRuntime().availableProcessors();

    private static final AtomicInteger CPU_SEQ = new AtomicInteger();
    private static final AtomicInteger IO_SEQ = new AtomicInteger();

    /**
     * CPU 密集型线程池：适合计算、加解密、序列化等几乎不阻塞的任务。
     * 线程数 = N + 1：多出的 1 个用于在某个线程偶发缺页/暂停时补位，保证 CPU 不空转。
     */
    @Bean
    public ThreadPoolExecutor cpuPool() {
        System.out.println("current cpu num: " + CPU_COUNT);
        return new ThreadPoolExecutor(
                CPU_COUNT + 1,                          // corePoolSize
                CPU_COUNT + 1,                          // maximumPoolSize（CPU 密集不需要弹性）
                60, TimeUnit.SECONDS,                   // keepAliveTime
                new ArrayBlockingQueue<>(64),           // 有界队列，防止任务堆积
                r -> {                                  // 自定义线程工厂：统一命名
                    Thread t = new Thread(r);
                    t.setName("cpu-pool-" + CPU_SEQ.incrementAndGet());
                    return t;
                },
                new ThreadPoolExecutor.CallerRunsPolicy() // 不丢任务，调用方降速兜底
        );
    }

    /**
     * IO 密集型线程池：适合调用下游 RPC / DB / HTTP 等大量阻塞等待的任务。
     * 线程给足（2N~4N），让 CPU 在部分线程阻塞等待时仍有活干；
     * 拒绝策略用 Abort，让调用方显式感知过载（比静默丢弃安全）。
     */
    @Bean
    public ThreadPoolExecutor ioPool() {
        return new ThreadPoolExecutor(
                CPU_COUNT * 2,                          // corePoolSize
                CPU_COUNT * 4,                          // maximumPoolSize（IO 密集允许弹性扩容）
                60, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(256),
                r -> {
                    Thread t = new Thread(r);
                    t.setName("io-pool-" + IO_SEQ.incrementAndGet());
                    return t;
                },
                new ThreadPoolExecutor.AbortPolicy()
        );
    }
}
