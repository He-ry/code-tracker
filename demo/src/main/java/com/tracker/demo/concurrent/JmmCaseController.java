package com.tracker.demo.concurrent;

import cn.dev33.satoken.annotation.SaIgnore;
import com.tracker.framework.domain.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * JMM（Java 内存模型）案例集合 —— 八大模块学习路线的【模块一】。
 * 每个接口都是一个可运行的观察实验，返回值里带解释。
 * 建议按顺序在 Swagger 里调用：visibility -> reorder -> happensBefore。
 *
 * <p>【八大模块路线图】（每个模块一个 controller，学完一个开下一个）
 * <ol>
 *   <li>JMM 内存模型（本类：可见性 / 原子性 / 有序性 / happens-before / 指令重排）</li>
 *   <li>锁机制与线程同步（synchronized 底层 / Monitor / 锁升级 / volatile 原理）</li>
 *   <li>CAS 与原子类（ABA / Atomic 系列 / LongAdder / Unsafe 与 VarHandle）</li>
 *   <li>Lock 锁体系（ReentrantLock / 公平非公平 / ReadWriteLock / StampedLock）</li>
 *   <li>AQS 核心原理（state / CLH 队列 / acquire-release / Condition）</li>
 *   <li>并发工具类（CountDownLatch / CyclicBarrier / Semaphore / Exchanger / Phaser）</li>
 *   <li>并发容器与线程通信（ConcurrentHashMap / BlockingQueue / ThreadLocal）</li>
 *   <li>实战与问题排查（死锁 / 活锁饥饿 / CPU 飙高 / 资源竞争）</li>
 * </ol>
 *
 * <p>【JMM 是什么】
 * 一套"契约"：规定线程什么时候【必须】看到别的线程的写入、什么情况下【允许】重排指令。
 * 它不是任何具体硬件的描述，而是 JVM 对所有 CPU（x86 / ARM / ...）的统一抽象——
 * 你按契约写代码，JVM 保证程序在任何硬件上语义一致。
 *
 * <p>【主内存与工作内存】
 * 共享变量存在主内存；每个线程有自己的工作内存（寄存器 + 缓存 + 编译器优化的抽象）。
 * 线程读写共享变量都在自己的工作内存里进行，何时刷回主内存、何时重新加载，
 * 由 JMM 说了算。三大性质对应三类问题：
 * <ul>
 *   <li>原子性：一个操作会不会被别的线程插队打断（案例：ThreadPoolCaseController#safety 的裸 int）</li>
 *   <li>可见性：一个线程的写入，别的线程什么时候能看见（本类案例 1）</li>
 *   <li>有序性：代码书写顺序 != 实际执行顺序（本类案例 2）</li>
 * </ul>
 */
@Slf4j
@RestController
@RequestMapping("/demo/jmm")
@Tag(name = "JMM内存模型案例", description = "模块一：可见性 / 指令重排 / happens-before")
public class JmmCaseController {

    /**
     * 案例 1：可见性 —— "主线程把 stop 改成 true，工作线程凭什么看得见？"
     *
     * <p>【实验设计】
     * 后台线程空转盯一个 stop 标志；主线程睡 400ms 后把 stop 置 true。
     * 同样的剧情跑两轮：第一轮普通变量，第二轮 volatile 变量，对比两轮的下场。
     *
     * <p>【为什么普通变量可能看不见】
     * JIT 会把热点循环里的共享变量读取优化成"读一次放寄存器里反复用"（读外提），
     * 线程从此盯着自己工作内存里的旧值永远转下去。
     * volatile 的两个作用：① 禁止这种优化，每次都强制从主内存取最新值；
     * ② 禁止相关指令重排。注意它依然【不保证原子性】——救不了 count++（案例 5 已证）。
     *
     * <p>【防呆设计】
     * 循环带自增上限：就算全程看不见 stop，数到上限也会自己退出，
     * 不会真的留下一个烧 CPU 的死循环线程。
     */
    @SaIgnore
    @GetMapping("/visibility")
    @Operation(summary = "可见性实验", description = "同一个 stop 标志，加不加 volatile，后台线程的命运对比")
    public Result<Map<String, Object>> visibility() {
        // ---- 第一轮：普通变量（用数组包一层，让 lambda 能写它：引用不变、内容可变）----
        boolean[] plainFlag = new boolean[1];
        FlagProbe plainProbe = new FlagProbe(() -> plainFlag[0]);
        Thread plainThread = new Thread(plainProbe, "vis-plain");
        long t1 = System.currentTimeMillis();
        plainThread.start();
        sleep(400);            // 先让循环"热"起来，JIT 才会做读外提优化，实验效果才稳定
        plainFlag[0] = true;   // 主线程的写入……对方不一定看得见
        joinQuietly(plainThread, 10_000);
        long plainMs = System.currentTimeMillis() - t1;

        // ---- 第二轮：volatile 变量（volatile 只能修饰字段，所以用个小盒子装）----
        VolatileFlag volatileFlag = new VolatileFlag();
        FlagProbe volatileProbe = new FlagProbe(() -> volatileFlag.stop);
        Thread volatileThread = new Thread(volatileProbe, "vis-volatile");
        long t2 = System.currentTimeMillis();
        volatileThread.start();
        sleep(400);
        volatileFlag.stop = true;   // volatile 写：立即刷回主内存，并让其它线程的下次读取必见
        joinQuietly(volatileThread, 10_000);
        long volatileMs = System.currentTimeMillis() - t2;

        log.info(">>>>>> 可见性实验结束：plain -> {} | volatile -> {}", plainProbe.exitReason, volatileProbe.exitReason);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("plain", outcome(plainProbe));
        data.put("plainMs", plainMs);
        data.put("volatile", outcome(volatileProbe));
        data.put("volatileMs", volatileMs);
        data.put("explain", "两轮都在启动后 400ms 收到 stop=true。volatile 轮立刻看见并退出（约 400ms）；"
                + "plain 轮如果 JIT 已把读取外提到寄存器，就永远看不见，直到数满自旋上限才退出（耗时明显更长）。"
                + "如果 plain 也提前退出了，说明 JIT 还没来得及优化——多重启几次再试。"
                + "这就是 ThreadPoolCaseController#safety 里'volatile 只解决可见性'的那半边故事");
        return Result.success(data);
    }

    /**
     * 案例 2：有序性（指令重排）—— "x=0 && y=0 是怎么跑出来的？"
     *
     * <p>【实验设计】经典的 Dekker 对撞：两个线程各写自己的变量、再读对方的
     * <pre>
     *   线程1: a = 1; x = b;      线程2: b = 1; y = a;
     * </pre>
     * 按单线程直觉：自己"写 1"一定在"读对方"之前，所以 x、y 不可能同时为 0
     * （最坏也是一个 0 一个 1）。但重复几十万次，能抓到 (0,0)：
     * 两个线程的"写"都还没离开各自的 CPU 写缓冲区（store），"读"（load）就先执行了
     * —— store-load 重排。x86 这种强序 CPU 都会重排它，弱序的 ARM 上更常见。
     *
     * <p>【这解释了什么】
     * 为什么双重检查锁单例的实例字段必须 volatile、为什么"我这行代码明明在上面，
     * 怎么效果像在下面"的诡异 bug 存在。JMM 允许编译器/CPU 在【不改变单线程语义】的
     * 前提下任意重排；要禁止，就得插内存屏障（volatile 读写、锁）。
     */
    @SaIgnore
    @GetMapping("/reorder")
    @Operation(summary = "指令重排实验", description = "几十万次并发对撞，统计 (0,0) 出现次数——重排的铁证")
    public Result<Map<String, Object>> reorder(@RequestParam(defaultValue = "100000") int iterations) {
        if (iterations < 1000 || iterations > 2000000) {
            throw new IllegalArgumentException("iterations 取 1000~2000000");
        }
        log.info(">>>>>> 重排实验开始：{} 轮对撞", iterations);

        // 变量都用数组包一层，让 lambda 能读写（内容可变、引用不变）
        int[] a = new int[1], b = new int[1], x = new int[1], y = new int[1];
        // go 是"发令枪"（AtomicInteger 的读写带 volatile 语义）：
        // 主线程先重置变量再开枪，两个 worker 看到枪响时一定能看到重置后的 0
        AtomicInteger go = new AtomicInteger();
        AtomicInteger done = new AtomicInteger();

        Thread w1 = new Thread(() -> {
            for (int round = 1; round <= iterations; round++) {
                while (go.get() < round) { /* 自旋等发令 */ }
                a[0] = 1;      // 写自己的
                x[0] = b[0];   // 读对方的 —— 和上一行之间没有屏障，就可能被重排
                done.incrementAndGet();
            }
        }, "reorder-w1");
        Thread w2 = new Thread(() -> {
            for (int round = 1; round <= iterations; round++) {
                while (go.get() < round) { }
                b[0] = 1;
                y[0] = a[0];
                done.incrementAndGet();
            }
        }, "reorder-w2");

        long start = System.currentTimeMillis();
        w1.start();
        w2.start();
        int bothZero = 0;
        for (int round = 1; round <= iterations; round++) {
            a[0] = 0; b[0] = 0; x[0] = 0; y[0] = 0;   // 重置上一轮
            done.set(0);
            go.incrementAndGet();                      // 开枪
            while (done.get() < 2) { }                 // 等两个 worker 都跑完本轮
            if (x[0] == 0 && y[0] == 0) {
                bothZero++;                            // 抓到一次重排铁证
            }
        }
        joinQuietly(w1, 10_000);
        joinQuietly(w2, 10_000);
        long costMs = System.currentTimeMillis() - start;

        log.info(">>>>>> 重排实验结束：{} 轮里出现 (0,0) 共 {} 次，耗时 {}ms", iterations, bothZero, costMs);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("iterations", iterations);
        data.put("bothZeroCount", bothZero);
        data.put("costMs", costMs);
        data.put("explain", "每轮两线程各执行'写自己的 + 读对方的'。按代码顺序 x、y 不可能同时为 0，"
                + "但 bothZeroCount > 0 证明了两件事同时发生：线程1 读 b 时线程2 的 b=1 还没生效，"
                + "且线程2 读 a 时线程1 的 a=1 也还没生效——写进了 CPU 写缓冲区却还没落地，读先跑了。"
                + "这就是'代码顺序 != 执行顺序'。若 bothZeroCount == 0，把 iterations 调到 500000 再试。"
                + "这也是 DCL 单例必须加 volatile 的根本原因");
        return Result.success(data);
    }

    /**
     * 案例 3：happens-before —— "不用 volatile 也能安全通信的官方渠道"
     *
     * <p>【happens-before（简称 HB）是什么】
     * JMM 不靠"运气好所以看得见"，而是定义了一组硬规则：A happens-before B，
     * 则 A 的写入对 B 可见、且 A 的效果先于 B 生效。最常用的五条 + 一条传递性：
     * <ol>
     *   <li>程序顺序规则：单线程内，前面的操作 HB 后面的（仅对单线程自己成立）</li>
     *   <li>volatile 规则：volatile 写 HB 后续任意线程对同一变量的读</li>
     *   <li>锁规则：解锁 HB 后续对同一把锁的加锁</li>
     *   <li>start 规则：thread.start() 之前的写入 HB 新线程里的任意操作</li>
     *   <li>join 规则：线程内的写入 HB join() 返回之后的代码</li>
     *   <li>传递性：A HB B 且 B HB C，则 A HB C</li>
     * </ol>
     *
     * <p>【实验设计】
     * 工作线程往一个【普通 int】里写 42（无 volatile、无锁）：
     * 正面组主线程 join 之后读——一定能读到 42，依据是规则 5；
     * 对照组不 join 只 sleep——实践里也"往往"能读到，但契约上没有任何保证，
     * 换个 JVM / CPU / JIT 版本就可能翻车。JMM 要的是"保证"，不是"碰巧"。
     */
    @SaIgnore
    @GetMapping("/happens-before")
    @Operation(summary = "happens-before 实验", description = "join 的隐藏福利：普通变量也能安全读到")
    public Result<Map<String, Object>> happensBefore() {
        // ---- 正面组：join 建立 happens-before ----
        int[] answer = new int[1];
        Thread worker = new Thread(() -> {
            sleep(200);
            answer[0] = 42;   // 普通 int，没有任何同步措施
        }, "hb-worker");
        worker.start();
        // join 的隐藏福利：worker 里的一切写入 HB 于 join() 之后的代码，不需要 volatile
        joinQuietly(worker, 3000);
        int viaJoin = answer[0];

        // ---- 对照组：只 sleep 不 join，线程与主线程之间没有任何 HB 边 ----
        int[] answer2 = new int[1];
        Thread worker2 = new Thread(() -> {
            sleep(200);
            answer2[0] = 42;
        }, "hb-worker2");
        worker2.start();
        sleep(400);   // 睡够久"应该"写完了——但这只是赌运气，不是保证
        int viaSleep = answer2[0];
        joinQuietly(worker2, 3000);   // 补个 join 只是为了不留没结束的线程

        log.info(">>>>>> happens-before 实验结束：viaJoin={} | viaSleep={}", viaJoin, viaSleep);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("viaJoin", viaJoin);
        data.put("viaSleep", viaSleep);
        data.put("explain", "两个 worker 都往普通 int 写 42。viaJoin==42 是【契约保证】（join 规则）；"
                + "viaSleep 实践里也多半是 42，但那是【运气】——x86 缓存一致性够强而已，"
                + "JMM 并没承诺，编译器完全可以把主线程的读取优化成启动时的旧值 0。"
                + "一句话：要可见性，要么 volatile，要么想办法建立 HB 边（join / 锁 / 并发工具）");
        return Result.success(data);
    }

    // ==================== 以下是本类的实验器材 ====================

    /**
     * 可见性实验的探针：盯一个布尔条件，看见了就退出；
     * 一直看不见就数满 {@link #MAX_SPINS} 圈强制退出（防呆，不留烧 CPU 的线程）。
     * 循环体故意只有寄存器操作（没有任何方法调用/锁），JIT 才敢把普通变量的读取外提——
     * 这正是实验要观察的优化。
     */
    private static class FlagProbe implements Runnable {
        static final long MAX_SPINS = 2_000_000_000L;

        private final BooleanSupplier watch;
        long spins;
        String exitReason;

        FlagProbe(BooleanSupplier watch) {
            this.watch = watch;
        }

        @Override
        public void run() {
            long i = 0;
            while (!watch.getAsBoolean() && ++i < MAX_SPINS) { }
            spins = i;
            exitReason = watch.getAsBoolean() ? "看见 stop=true（可见性 OK）" : "数满上限退出，从没看见 stop（可见性失败）";
        }
    }

    /** volatile 只能修饰字段，所以实验里用它装那个 volatile 布尔 */
    private static class VolatileFlag {
        volatile boolean stop;
    }

    private static String outcome(FlagProbe probe) {
        return probe.exitReason + "，自旋 " + probe.spins + " 圈";
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** 带超时的 join：实验线程万一卡死，也不拖死 HTTP 线程 */
    private static void joinQuietly(Thread t, long timeoutMillis) {
        try {
            t.join(timeoutMillis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
