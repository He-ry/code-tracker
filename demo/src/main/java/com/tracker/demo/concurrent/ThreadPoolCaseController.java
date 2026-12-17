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
import java.util.concurrent.atomic.LongAdder;

/**
 * 线程池案例集合：每个接口都是一个可运行的观察实验，返回值里带解释。
 * 建议按顺序在 Swagger 里调用：config -> observe -> rejection -> virtual -> completable -> safety。
 */
@Slf4j
@RestController
@RequestMapping("/demo/thread")
@Tag(name = "线程池案例", description = "参数行为观察 / 拒绝策略对比 / 虚拟线程 / CompletableFuture 编排 / 线程安全与锁")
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
     *
     * <p>【CompletableFuture 是什么】
     * Future 的增强版。老 Future 提交任务后只能被动地 get() 死等；
     * CompletableFuture 是"主动的凭证"：任务一完成就自动触发下一步回调，
     * 还能把多个异步任务像流水线一样串联、合并、汇总——这套玩法就叫异步编排。
     *
     * <p>【本案例演示的 API，按出场顺序】
     * <ul>
     *   <li>supplyAsync(任务, 线程池)：把任务提交到线程池，立刻返回凭证，主线程不阻塞（要返回值）</li>
     *   <li>runAsync(任务, 线程池)：supplyAsync 的孪生兄弟，不要返回值（Runnable），用于"发完就忘"的旁路任务</li>
     *   <li>thenApply(函数)：转换结果 A -&gt; B，相当于 Stream 的 map</li>
     *   <li>thenCombine(另一个future, 合并函数)：两个并行任务都完成后把结果合成一个，总耗时 ≈ 较慢者</li>
     *   <li>exceptionally(函数)：上游抛异常时给降级值，相当于 try/catch</li>
     *   <li>allOf(f1, f2, ...)：等一批任务全部完成（返回 Void，结果要回各自 future 里取）</li>
     *   <li>join()：阻塞取最终结果（get() 的"不抛受检异常"版）</li>
     *
     * </ul>
     *
     * <p>【为什么必须传自定义线程池】
     * supplyAsync 不传第二个参数时用 ForkJoinPool.commonPool()：全 JVM 共享、
     * 只有 CPU核数-1 个线程。IO 阻塞任务一旦占满它，整个 JVM 的 parallelStream
     * 和其它无参异步任务会全部跟着卡死。生产代码一律显式传业务线程池（这里传 ioPool）。
     *
     * <p>【真实业务长什么样】
     * 一个页面要同时调用户服务、订单服务、风控服务：串行 100+200=300ms，
     * 并行编排后总耗时 ≈ 最慢的 200ms；风控这种非核心服务挂了就给降级值，
     * 不让一个支路故障拖垮整个页面。调 Swagger 的 /demo/thread/completable
     * 看 costMs 即可验证。
     *
     * 分类	API	核心用途
     * 创建任务	runAsync	无返回值异步任务
     * 创建任务	supplyAsync	有返回值异步任务
     * 获取结果	join	阻塞等待结果
     * 获取结果	get	阻塞等待，支持超时
     * 转换结果	thenApply	接收并转换结果
     * 消费结果	thenAccept	接收并消费结果
     * 后续操作	thenRun	不关心结果，执行后续操作
     * 线程控制	thenApplyAsync	异步执行后续阶段
     * 任务合并	thenCombine	两个任务结果合并
     * 任务串联	thenCompose	依赖上一个任务执行
     * 批量等待	allOf	等待所有任务完成
     * 竞争执行	anyOf	任意一个任务完成即可继续
     * 异常处理	exceptionally	异常恢复
     * 异常处理	handle	同时处理成功和异常
     * 异常处理	whenComplete	完成后执行观察操作
     */
    @SaIgnore
    @GetMapping("/completable")
    @Operation(summary = "CompletableFuture 编排", description = "supplyAsync/runAsync 提交 / thenApply 转换 / thenCombine 并行合并 / exceptionally 降级 / allOf 汇总")
    public Result<Map<String, Object>> completable() {
        long start = System.currentTimeMillis();

        // ========== 第 1 步：supplyAsync —— 提交异步任务，立刻拿到"凭证" ==========
        // 这两行执行完不到 1ms：任务被丢进 ioPool 后台跑，主线程继续往下走。
        // 凭证（future）此刻还没有结果，任务跑完后结果会自动填进去。
        // 用法：CompletableFuture.supplyAsync(() -> 要计算的值, 线程池)
        //      - 有返回值用 supplyAsync；只干活无返回值用 runAsync（第 2 步演示）
        //      - 第二个参数生产上必须传业务线程池，理由见方法注释
        CompletableFuture<String> userFuture = CompletableFuture.supplyAsync(() -> {
            sleep(100);                    // 模拟调用户接口耗时 100ms
            return "用户信息";
        }, ioPool);

        // 两个 supplyAsync 之间没有任何等待 —— 这就是"并行调两个下游"
        CompletableFuture<String> orderFuture = CompletableFuture.supplyAsync(() -> {
            sleep(200);                    // 模拟调订单接口耗时 200ms
            return "订单列表";
        }, ioPool);

        // ========== 第 2 步：runAsync —— 没有返回值的"发完就忘"任务 ==========
        // 用法：CompletableFuture.runAsync(() -> 要干的活, 线程池)
        //      - 和 supplyAsync 是一对孪生兄弟，只差在"要不要返回值"：
        //          supplyAsync 收 Supplier，任务要 return，凭证是 CompletableFuture<String> 等具体类型
        //          runAsync    收 Runnable，任务不 return，凭证固定是 CompletableFuture<Void>（join 拿到的永远是 null）
        //      - 典型场景：埋点上报 / 审计日志 / 发消息通知 / 刷新缓存 —— 主流程不关心结果，也不等它
        //      - 凭证虽然不带值，但仍有用：可以挂 exceptionally（下面演示）、也可以留着引用事后 join 等它完成
        //      - 【大坑】发完就忘 + 从不 join = 任务里抛的异常被静默吞掉，控制台一行都看不到！
        //        所以即使不等结果，也务必挂一个 exceptionally 把错误日志记下来
        CompletableFuture.runAsync(() -> {
            // 看控制台：这行日志的线程名是 io-pool-N —— 它跑在 ioPool 里，而不是处理请求的 HTTP 线程上
            log.info("[runAsync] 旁路任务：记录一次访问审计，线程={}", Thread.currentThread().getName());
        }, ioPool).exceptionally(ex -> {
            log.error("[runAsync] 审计任务失败（不挂 exceptionally 的话这个错会被静默吞掉）", ex);
            return null;   // Void 拿不到实例，降级值只能给 null
        });
        // 注意这里故意不 join —— 发完就忘，不给接口增加任何耗时；
        // 接口返回后它可能还在跑，这条日志会出现在响应之后的控制台里

        // ========== 第 3 步：thenApply —— 单个结果的转换（A -> B） ==========
        // 用法：fut.thenApply(value -> 转换逻辑)
        //      - 和 Stream.map 一个意思；返回新的 CompletableFuture，可以继续往下链
        //      - 默认不开新线程：由"完成上一个任务的线程"或调用线程执行，这里只拼字符串，够快不必切线程
        //      - 姐妹方法：thenAccept(消费结果、无返回值) / thenRun(不看结果只执行动作)
        CompletableFuture<String> decoratedUser = userFuture.thenApply(user -> "【" + user + "】");

        // ========== 第 4 步：thenCombine —— 两个并行任务都完成后合并 ==========
        // 用法：futA.thenCombine(futB, (a, b) -> 合并逻辑)
        //      - 谁慢等谁：用户 100ms 先完成，但要等订单的 200ms
        //      - 所以下面 join() 返回时总耗时 ≈ 200ms，而不是串行的 100+200=300ms
        //      - join()：阻塞当前线程直到流水线出结果；get() 功能相同但抛受检异常，join 写起来省事
        String merged = decoratedUser
                .thenCombine(orderFuture, (user, order) -> user + " + " + order)
                .join();

        // ========== 第 5 步：exceptionally —— 降级兜底，相当于 catch ==========
        // 用法：fut.exceptionally(ex -> 降级值)
        //      - 上游流水线任何一步抛的异常都会被它拦下，返回兜底值，主流程完全无感
        //      - 不加它的话，异常会在 join() 处以 CompletionException 的形式炸出来
        //      - 姐妹方法：handle((result, ex) -> ...) —— 成功失败都要处理时用（ex 为 null 即成功）
        //      - 防卡死还可加超时：orTimeout(500, MILLIS) 超时抛异常 /
        //        completeOnTimeout(默认值, 500, MILLIS) 超时给默认值
        String riskResult = CompletableFuture.<String>supplyAsync(() -> {
                    throw new RuntimeException("下游挂了");   // 模拟一个必定失败的风控调用
                }, ioPool)
                .exceptionally(ex -> {
                    log.warn("风控调用失败，触发降级: {}", ex.getMessage());
                    return "降级默认值";
                })
                .join();   // 拿到的是降级值，不会抛异常

        // ========== 第 6 步：allOf —— 等一批任务全部完成 ==========
        // 用法：CompletableFuture.allOf(f1, f2, ...)
        //      - 返回 CompletableFuture<Void>：只有"完成"这个状态，不携带结果
        //      - 所以 allOf 之后想拿数据，得回各自的 future 里再 join（常配合流式收集结果）
        //      - 姐妹方法 anyOf(...)：任意一个完成就算完成，可用于"多副本抢答取最快"
        //      - 这里两个任务早在第 4 步就被 join 等完了，所以这行瞬间返回，仅作用法演示
        CompletableFuture.allOf(userFuture, orderFuture).join();

        long costMs = System.currentTimeMillis() - start;

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("merged", merged);
        data.put("riskResult", riskResult);
        data.put("audit", "runAsync 已异步发出（发完就忘）：审计日志见控制台，线程名 io-pool-*，且不影响 costMs");
        data.put("costMs", costMs);
        data.put("explain", "100ms 和 200ms 的两个下游并行跑，总耗时 ≈ 200ms（串行要 300ms），看 costMs 即可验证。"
                + "supplyAsync 提交(要返回值) / runAsync 提交(发完就忘) / thenApply 转换 / thenCombine 合并 / "
                + "exceptionally 降级 / allOf 汇总 / join 取值，是异步编排最常用的七板斧；"
                + "每一步的详细用法都写在源码注释里（ThreadPoolCaseController#completable）");
        return Result.success(data);
    }

    /**
     * 案例 5：线程安全 —— "10 个线程各自自增 10 万次，结果该是多少？"
     *
     * <p>【为什么学这个】
     * 前四个案例有个隐藏前提：任务之间互不共享数据（各睡各的、各返回各的），怎么并发都不会出错。
     * 真实业务里线程总要碰同一份数据（计数、缓存、Map、库存），这时就会撞上
     * 并发第一大坑：竞态条件（race condition）—— 本案例现场复现它。
     *
     * <p>【实验设计】
     * threads 个线程同时对一个计数器各自自增 loops 次，理论总数 = threads × loops。
     * 五种写法各跑一遍，对比"结果对不对"和"跑多快"：
     * <ul>
     *   <li>裸 int：count++ 不是一步操作，结果 &lt; 理论值（丢失更新）</li>
     *   <li>volatile int：可见性有了，但 ++ 仍不原子，照样丢更新（最常见的"错误急救"）</li>
     *   <li>synchronized：悲观锁，结果精确，但线程全排队，通常最慢</li>
     *   <li>AtomicInteger：CAS 乐观锁，结果精确，无锁化吞吐高</li>
     *   <li>LongAdder：分段累加，高并发计数的最优解（QPS 统计就用它）</li>
     * </ul>
     */
    @SaIgnore
    @GetMapping("/safety")
    @Operation(summary = "线程安全实验", description = "裸int / volatile / synchronized / Atomic / LongAdder 五种计数器对对碰")
    public Result<Map<String, Object>> safety(@RequestParam(defaultValue = "10") int threads,
                                              @RequestParam(defaultValue = "100000") int loops) {
        if (threads < 2 || threads > 100 || loops > 1000000) {
            throw new IllegalArgumentException("threads 取 2~100，loops 最大 1000000");
        }
        long expected = (long) threads * loops;
        log.info(">>>>>> 线程安全实验开始：{} 个线程 x 各自增 {} 次，理论总数 = {}", threads, loops, expected);

        // ========== 写法 1：裸 int —— 反面教材，"丢失更新"现场 ==========
        // count++ 看着是一行，字节码上是三步：读 plain[0] -> 加 1 -> 写回 plain[0]
        // 线程 A、B 同时读到 5，各自加成 6 再先后写回 —— 两次自增只生效一次，这就是丢失更新
        // （用 int[] 包一层是因为 lambda 只能捕获 final 变量：数组引用不变、内容可变）
        int[] plain = new int[1];
        long plainMs = timeRun(threads, loops, () -> plain[0]++);

        // ========== 写法 2：volatile —— 最常见的"错误急救" ==========
        // volatile 保证两件事：【可见性】（一个线程改了，别的线程立刻看到新值）+ 禁止指令重排
        // 但它不管【原子性】：++ 依旧是"读-改-写"三步，别的线程照样能插进来
        // 【结论】丢更新照旧 —— volatile != 线程安全，这是生产代码里最高频的误用
        VolatileCounter vc = new VolatileCounter();
        long volatileMs = timeRun(threads, loops, vc::inc);

        // ========== 写法 3：synchronized —— 悲观锁："先锁门再干活" ==========
        // 用法：synchronized (锁对象) { 必须原子的代码 }，锁对象相当于卫生间的门锁
        //      - 同一时刻只放一个线程进代码块，其余阻塞排队
        //      - 结果精确；代价是这一段并行度归零（10 个线程排队串行），耗时通常最大
        //      - 姐妹方案 ReentrantLock：显式 lock/unlock，多了 tryLock 超时、公平锁、多条件变量
        Object lock = new Object();
        int[] syncCount = new int[1];
        long syncMs = timeRun(threads, loops, () -> {
            synchronized (lock) {
                syncCount[0]++;
            }
        });

        // ========== 写法 4：AtomicInteger —— 乐观锁 / CAS ==========
        // incrementAndGet 的原理（Compare-And-Swap）：循环里"读旧值 -> 算新值 ->
        // 用 CPU 一条指令完成'内存里还是旧值才写入'，发现被人抢先了就重试"
        // 不加锁不阻塞，冲突少时吞吐远好于 synchronized
        // 案例 1/2 里的 done、callerRan 用的就是它 —— 换成裸 int，那些统计数字也会是错的
        AtomicInteger atomic = new AtomicInteger();
        long atomicMs = timeRun(threads, loops, atomic::incrementAndGet);

        // ========== 写法 5：LongAdder —— JDK8 专为高并发计数准备 ==========
        // 思路：不硬扛冲突，把一个计数器拆成多个 Cell 分头累加，sum() 时再合并 —— 冲突面大幅变小
        // 竞争越激烈优势越明显；注意它只适合纯计数（要"先比较再做逻辑"仍得用 Atomic 系列）
        LongAdder adder = new LongAdder();
        long adderMs = timeRun(threads, loops, adder::increment);

        log.info(">>>>>> 线程安全实验结束：expected={} | plain={} | volatile={} | sync={} | atomic={} | adder={} | "
                        + "耗时 plain={}ms volatile={}ms sync={}ms atomic={}ms adder={}ms",
                expected, plain[0], vc.v, syncCount[0], atomic.get(), adder.sum(),
                plainMs, volatileMs, syncMs, atomicMs, adderMs);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("expected", expected);
        data.put("plain", outcome(plain[0], expected));
        data.put("plainMs", plainMs);
        data.put("volatile", outcome(vc.v, expected));
        data.put("volatileMs", volatileMs);
        data.put("synchronized", outcome(syncCount[0], expected));
        data.put("synchronizedMs", syncMs);
        data.put("atomic", outcome(atomic.get(), expected));
        data.put("atomicMs", atomicMs);
        data.put("longAdder", outcome(adder.sum(), expected));
        data.put("longAdderMs", adderMs);
        data.put("explain", "expected = threads × loops。plain 和 volatile 通常 < expected（丢更新，"
                + "多调几次数值还不一样 —— 这就是竞态条件的'不可复现'）；后三种精确等于 expected。"
                + "耗时通常 longAdder <= atomic < synchronized。选型一句话：复合操作要原子 -> 锁或 CAS；"
                + "纯计数统计 -> LongAdder；volatile 只解决可见性，救不了 ++");
        return Result.success(data);
    }

    /**
     * 起 threads 个线程同时开跑，每个线程把 action 执行 loops 次，全部结束后返回耗时。
     * 用原生 Thread 而不是线程池：实验语义就是"同时起跑、全部到齐"，start/join 最直观。
     */
    private static long timeRun(int threads, int loops, Runnable action) {
        Thread[] ts = new Thread[threads];
        for (int i = 0; i < threads; i++) {
            ts[i] = new Thread(() -> {
                for (int j = 0; j < loops; j++) {
                    action.run();
                }
            }, "race-worker");
        }
        long t0 = System.currentTimeMillis();
        for (Thread t : ts) {
            t.start();
        }
        for (Thread t : ts) {
            try {
                t.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return System.currentTimeMillis() - t0;
    }

    /** 把实验结果格式化成 "实际值 ✓/❌丢了几个" 的小工具 */
    private static String outcome(long got, long expected) {
        return got == expected ? got + " ✓正确" : got + " ❌丢失更新 " + (expected - got);
    }

    /** 专门用来演示"volatile 也救不了 ++"的计数器：字段加了 volatile，++ 依然丢更新 */
    private static class VolatileCounter {
        volatile int v;

        void inc() {
            v++;
        }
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
