package com.tracker.demo.concurrent;

import cn.dev33.satoken.annotation.SaIgnore;
import com.tracker.framework.domain.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 线程池案例集合：每个接口都是一个可运行的观察实验，返回值里带解释。
 * 建议按顺序在 Swagger 里调用：config -> observe -> rejection -> virtual -> completable。
 */
@Slf4j
@RestController
@RequestMapping("/demo/thread")
@Tag(name = "线程池案例", description = "参数行为观察 / 拒绝策略对比 / 虚拟线程 / CompletableFuture 编排")
public class ThreadPoolCaseController {

    @Resource
    private ThreadPoolExecutor cpuPool;

    @Resource
    private ThreadPoolExecutor ioPool;

    /**
     * 案例 0：看一眼配置类里两个线程池 Bean 的实际参数，以及当前机器的 CPU 核数。
     */
    @SaIgnore
    @GetMapping("/config")
    @Operation(summary = "查看线程池配置", description = "inspect cpuPool / ioPool 的七大参数")
    public Result<Map<String, Object>> config() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("cpuCount", Runtime.getRuntime().availableProcessors());
        data.put("cpuPool", poolInfo(cpuPool));
        data.put("ioPool", poolInfo(ioPool));
        return Result.success(data);
    }

    private Map<String, Object> poolInfo(ThreadPoolExecutor pool) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("corePoolSize", pool.getCorePoolSize());
        m.put("maximumPoolSize", pool.getMaximumPoolSize());
        m.put("keepAliveSeconds", pool.getKeepAliveTime(TimeUnit.SECONDS));
        m.put("queueType", pool.getQueue().getClass().getSimpleName());
        m.put("queueCapacity", pool.getQueue().remainingCapacity() + pool.getQueue().size());
        m.put("rejectedHandler", pool.getRejectedExecutionHandler().getClass().getSimpleName());
        m.put("activeCount", pool.getActiveCount());
        m.put("completedCount", pool.getCompletedTaskCount());
        return m;
    }

    /**
     * 案例 1：亲眼观察"核心线程 -> 排队 -> 扩容 -> 拒绝"的完整流程。
     * 池子故意配小：core=2, max=4, queue=2，提交 10 个各睡 400ms 的任务，
     * 每 150ms 采样一次指标，返回时间线。
     */
    @SaIgnore
    @GetMapping("/pool/observe")
    @Operation(summary = "观察线程池执行流程（过程打印在控制台）", description = "core=2 max=4 queue=2，逐次打印每个任务的去向，详细过程看 IDEA 控制台")
    public Result<Map<String, Object>> poolObserve(@RequestParam(defaultValue = "10") int taskCount,
                                                   @RequestParam(defaultValue = "400") int taskMillis) {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(
                2, 4, 60, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(2),
                r -> new Thread(r, "observe-worker"),
                new ThreadPoolExecutor.CallerRunsPolicy());

        log.info(">>>>>> 观察开始：core=2, max=4, queue=2, 拒绝=CallerRuns，每个任务睡 {}ms", taskMillis);

        AtomicInteger callerRan = new AtomicInteger();
        long start = System.currentTimeMillis();
        for (int i = 1; i <= taskCount; i++) {
            int beforePool = pool.getPoolSize();
            int beforeQueue = pool.getQueue().size();
            long t0 = System.currentTimeMillis();
            pool.submit(() -> sleep(taskMillis));
            long cost = System.currentTimeMillis() - t0;
            int afterPool = pool.getPoolSize();
            int afterQueue = pool.getQueue().size();

            // 根据 submit 前后状态变化 + 耗时，推断这次任务走了哪条路
            String action;
            if (cost >= taskMillis) {
                action = "队列满且线程到 max，CallerRuns：主线程被拖去自己执行（submit 卡了 " + cost + "ms）";
                callerRan.incrementAndGet();
            } else if (afterPool > beforePool) {
                action = "新建线程执行（poolSize " + beforePool + "->" + afterPool + "）";
            } else if (afterQueue > beforeQueue) {
                action = "进入队列排队（queueSize " + beforeQueue + "->" + afterQueue + "）";
            } else {
                action = "被空闲线程立即领走（submit 返回时已完成排队动作）";
            }
            log.info("[submit#{}] {} | poolSize={} active={} queue={}",
                    i, action, afterPool, pool.getActiveCount(), afterQueue);
        }

        // 提交完立刻 shutdown：不再接受新任务，让池子排空后终止。
        // 注意顺序：如果不 shutdown，核心线程默认永不回收，isTerminated 永远是 false，等待会一直空转！
        pool.shutdown();
        while (!pool.isTerminated()) {
            try {
                pool.awaitTermination(50, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        long costMs = System.currentTimeMillis() - start;
        log.info(">>>>>> 观察结束：池子已完成 {} 个，主线程(CallerRuns)跑了 {} 个，总耗时 {}ms",
                pool.getCompletedTaskCount(), callerRan.get(), costMs);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("config", "core=2, max=4, queue=2, 拒绝=CallerRuns");
        data.put("taskCount", taskCount);
        data.put("callerRan", callerRan.get());
        data.put("poolCompleted", pool.getCompletedTaskCount());
        data.put("costMs", costMs);
        data.put("explain", "逐任务的去向日志打印在控制台（log.info），响应里只有汇总。"
                + "对照四阶段看：前 2 个任务新建核心线程 -> 第 3/4 个进队列 -> 第 5/6 个队列满了扩容非核心线程"
                + " -> 第 7 个开始触发 CallerRuns（submit 卡 400ms，主线程被拖去干活）"
                + "。注意 poolCompleted + callerRan == taskCount，completed 不统计主线程自己跑的任务");
        return Result.success(data);
    }

    /**
     * 案例 2：四种拒绝策略对比。
     * 池子故意压到极限：core=1, max=1, queue=2，连续提交 10 个任务不做等待。
     * 每个任务的去向都打印在控制台：谁在执行、谁被拒绝、谁被静默丢弃。
     */
    @SaIgnore
    @GetMapping("/pool/rejection")
    @Operation(summary = "拒绝策略对比（过程打印在控制台）", description = "core=1 max=1 queue=2，提交 10 个任务，对比四种策略的表现，详细过程看 IDEA 控制台")
    public Result<Map<String, Object>> rejection(@RequestParam(defaultValue = "CallerRunsPolicy") String policy,
                                                 @RequestParam(defaultValue = "10") int taskCount) {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1,
                1,
                0,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(2),
                r -> new Thread(r, "rej-worker"),
                switch (policy) {
                    case "AbortPolicy" -> new ThreadPoolExecutor.AbortPolicy();
                    case "DiscardPolicy" -> new ThreadPoolExecutor.DiscardPolicy();
                    case "DiscardOldestPolicy" -> new ThreadPoolExecutor.DiscardOldestPolicy();
                    case "CallerRunsPolicy" -> new ThreadPoolExecutor.CallerRunsPolicy();
                    default -> throw new IllegalArgumentException("未知策略: " + policy + "，可选 Abort/Discard/DiscardOldest/CallerRuns");
                });

        int taskMillis = 100;
        log.info(">>>>>> 拒绝策略实验开始：policy={}, core=1, max=1, queue=2, 提交 {} 个任务，每个睡 {}ms",
                policy, taskCount, taskMillis);

        AtomicInteger done = new AtomicInteger();
        int rejected = 0;
        int callerRan = 0;
        long start = System.currentTimeMillis();
        for (int i = 1; i <= taskCount; i++) {
            final int seq = i; // lambda 只能捕获事实上的 final 变量
            try {
                // CallerRuns 的特征：submit 会"卡住"约一个任务时长，因为主线程被拖去同步执行了
                long t0 = System.currentTimeMillis();
                pool.submit(() -> {
                    // 任务真正开始跑时才打印：被 Discard 静默丢掉的任务在控制台里"缺席"，一眼就能看出来
                    log.info("    [task#{}] 开始执行，线程={}", seq, Thread.currentThread().getName());
                    sleep(taskMillis);
                    done.incrementAndGet();
                });
                long cost = System.currentTimeMillis() - t0;
                if (cost >= taskMillis) {
                    callerRan++;
                    log.info("[submit#{}] CallerRuns：submit 卡了 {}ms，任务被 [{}] 同步执行了（反压）",
                            i, cost, Thread.currentThread().getName());
                } else {
                    log.info("[submit#{}] 提交成功（{}ms）| poolSize={} active={} queue={}",
                            i, cost, pool.getPoolSize(), pool.getActiveCount(), pool.getQueue().size());
                }
            } catch (RejectedExecutionException e) {
                rejected++; // AbortPolicy 走这里
                log.warn("[submit#{}] 被拒绝！AbortPolicy 抛出 RejectedExecutionException", i);
            }
        }
        pool.shutdown();
        while (!pool.isTerminated()) {
            try {
                pool.awaitTermination(50, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        long costMs = System.currentTimeMillis() - start;
        // 静默丢失 = 提交数 - 实际执行 - 主线程代跑 - 被拒绝：Discard/DiscardOldest 丢掉的任务没有任何异常
        int silentLost = taskCount - done.get() - callerRan - rejected;

        log.info(">>>>>> 拒绝策略实验结束：policy={} | 提交 {} 个，实际完成 {} 个（其中 CallerRuns 代跑 {} 个），"
                        + "Abort 拒绝 {} 个，静默丢弃 {} 个，总耗时 {}ms",
                policy, taskCount, done.get(), callerRan, rejected, silentLost, costMs);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("policy", policy);
        data.put("submitted", taskCount);
        data.put("rejected", rejected);
        data.put("callerRan", callerRan);
        data.put("silentLost", silentLost);
        data.put("done", done.get());
        data.put("costMs", costMs);
        data.put("explain", "每个任务的去向都打印在控制台（log.info），响应里只有汇总。"
                + "AbortPolicy: 拒绝的最多且主线程最快结束（done < submitted，丢任务！)"
                + " | CallerRuns: done == submitted 一个不丢，但 costMs 明显变长（主线程被拖去干活 = 反压）"
                + " | Discard/DiscardOldest: 同样 done < submitted，控制台里看不到被丢任务的“开始执行”日志，"
                + "且没有任何异常，最难排查");
        return Result.success(data);
    }

    /**
     * 案例 3：虚拟线程 vs 平台线程池。
     * 同样一批"睡 50ms 的 IO 任务"，分别用 200 个平台线程的池子和虚拟线程跑，对比耗时。
     */
    @SaIgnore
    @GetMapping("/virtual")
    @Operation(summary = "虚拟线程对比实验", description = "200 平台线程池 vs 虚拟线程跑同样的 IO 任务")
    public Result<Map<String, Object>> virtual(@RequestParam(defaultValue = "2000") int count,
                                               @RequestParam(defaultValue = "50") int sleepMs) {
        if (count > 20000) {
            throw new IllegalArgumentException("count 太大了，换个小点的数");
        }

        // ---- 平台线程池：200 个线程（线程是 OS 资源，200 已经不小了）----
        ExecutorService platform = Executors.newFixedThreadPool(200);
        long t1 = System.currentTimeMillis();
        CountDownLatch latch1 = new CountDownLatch(count);
        for (int i = 0; i < count; i++) {
            platform.submit(() -> {
                park(sleepMs);
                // 计数器-1
                latch1.countDown();
            });
        }
        try {
            // 等待计数器归零
            latch1.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        long platformMs = System.currentTimeMillis() - t1;
        platform.shutdown();

        // ---- 虚拟线程：轻量到可以为每个任务开一个，百万级也没压力 ----
        long t2 = System.currentTimeMillis();
        CountDownLatch latch2 = new CountDownLatch(count);
        List<Thread> vThreads = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Thread vt = Thread.ofVirtual().name("v-", i).start(() -> {
                park(sleepMs);
                latch2.countDown();
            });
            vThreads.add(vt);
        }
        for (Thread vt : vThreads) {
            try {
                // 等待指定线程终止
                vt.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        long virtualMs = System.currentTimeMillis() - t2;

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("taskCount", count);
        data.put("taskMillis", sleepMs);
        data.put("platformPoolMs", platformMs);
        data.put("platformPoolDesc", "200 个平台线程的池子，线程是瓶颈");
        data.put("virtualMs", virtualMs);
        data.put("virtualDesc", count + " 个虚拟线程全部并行，瓶颈只剩 sleep 本身");
        data.put("explain", "虚拟线程由 JVM 调度（挂在少量载体线程上），阻塞时让出载体线程而不是占着 OS 线程睡，"
                + "所以 IO 密集场景吞吐量吊打固定线程池；但 CPU 密集场景它没有优势。"
                + "虚拟线程是 Java 21 正式特性，本项目正好在用");
        return Result.success(data);
    }

    /**
     * 案例 4：CompletableFuture 异步编排 —— "并行调两个下游 + 合并结果 + 降级兜底"。
     */
    @SaIgnore
    @GetMapping("/completable")
    @Operation(summary = "CompletableFuture 编排", description = "thenCombine 并行合并 / allOf 汇总 / exceptionally 降级")
    public Result<Map<String, Object>> completable() {
        long start = System.currentTimeMillis();

        // 模拟并行调用两个下游接口（各 100ms / 200ms），注意要传自定义线程池，
        // 不传则用 ForkJoinPool.commonPool()：它只有 CPU核数-1 个线程，IO 场景会拖垮整个 JVM 的并行流/异步任务
        CompletableFuture<String> userFuture = CompletableFuture.supplyAsync(() -> {
            sleep(100);
            return "用户信息";
        }, ioPool);

        CompletableFuture<String> orderFuture = CompletableFuture.supplyAsync(() -> {
            sleep(200);
            return "订单列表";
        }, ioPool);

        // thenCombine：两个独立任务都完成后合并结果，总耗时约等于较慢的那个（200ms），而不是 300ms 串行
        String merged = userFuture.thenCombine(orderFuture, (user, order) -> user + " + " + order).join();

        // 模拟一个会失败的下游：exceptionally 相当于 catch，给降级值，不让异常打断主流程
        String riskResult = CompletableFuture.<String>supplyAsync(() -> {
                    throw new RuntimeException("下游挂了");
                }, ioPool)
                .exceptionally(ex -> {
                    log.warn("下游调用失败，触发降级: {}", ex.getMessage());
                    return "降级默认值";
                })
                .join();

        // allOf：等一批任务全部完成（返回 CompletableFuture<Void>，结果要去各个 future 里取）
        CompletableFuture.allOf(userFuture, orderFuture).join();

        long costMs = System.currentTimeMillis() - start;

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("merged", merged);
        data.put("riskResult", riskResult);
        data.put("costMs", costMs);
        data.put("explain", "100ms 和 200ms 的两个任务并行跑，总耗时 ≈ 200ms（串行要 300ms），"
                + "对比 costMs 即可验证。thenCombine 合并结果 / allOf 批量等待 / exceptionally 降级，"
                + "是异步编排最常用的三板斧");
        return Result.success(data);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * park 睡眠不抛 InterruptedException，虚拟线程实验里图个清净；
     * 真实业务里仍建议用 sleep / 有中断处理的阻塞调用。
     */
    private static void park(long millis) {
        java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(millis));
    }
}
