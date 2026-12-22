package com.tracker.demo.concurrent.concurrenthashmap;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Iterator;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * ConcurrentHashMap 深挖篇（第二轮）。
 * 第一轮（ConcurrentHashMapTest）学完：底层结构 / put 流程 / 扩容笔记 / sizeCtl。
 * 这一轮专补六个“没学透”的深水区，每个点配一个可运行实验：
 *
 * 1. spread 扰动函数：为什么 (h ^ (h>>>16)) 能救“只差高位”的撞车
 * 2. 树化的双重门槛：链长 ≥ 8 只是必要条件，table ≥ 64 才真树化，不够先扩容
 * 3. size() 的 LongAdder 思想：baseCount + CounterCell 分散计数，读时现拼
 * 4. 弱一致性三连：get 无锁不阻塞 / 计算中读不到 / 迭代器不抛 CME
 * 5. null 语义：key/value 都禁止 null —— 并发下二义性无解
 * 6. 复合操作原子性：containsKey+put 经典竞态 vs computeIfAbsent（含递归更新陷阱）
 *
 * 反射会读 JDK 内部字段（table / baseCount / counterCells），需要
 * --add-opens java.base/java.util.concurrent=ALL-UNNAMED
 * （已在 demo/pom.xml 的 surefire 配置里加好，直接 mvn test 不会报 InaccessibleObjectException）
 */
public class ConcurrentHashMapDeepTest {

    String mdPutVal = """
            putVal 完整流程（JDK 8 ~ 21 一脉相承）：
            1. key / value 判 null → 直接抛 NPE
            2. spread(key.hashCode())：(h ^ (h >>> 16)) & HASH_BITS，把高位混进低位
            3. table 为空 → initTable()：用 sizeCtl CAS 抢初始化权，抢到的线程建数组
            4. 目标桶为空 → CAS 放新 Node；CAS 失败说明有人抢先，自旋重试
            5. 桶头是 ForwardingNode(hash = MOVED = -1) → 说明正在扩容 → helpTransfer() 帮忙搬
            6. 否则 synchronized(桶头节点)：锁粒度 = 一个桶，不同桶天然并发
               - 链表尾插（尾插不破坏扩容时的节点顺序）
               - 链长到 8 → treeifyBin：table < 64 先扩容(tryPresize)，≥ 64 才转红黑树(TreeBin)
            7. addCount：计数 + 判断是否触发扩容（baseCount CAS 失败就散到 CounterCell）
            """;

    String mdTreeify = """
            树化的双重门槛：
            - TREEIFY_THRESHOLD = 8：链长到 8 只是“开始考虑”树化
            - MIN_TREEIFY_CAPACITY = 64：table 长度不到 64，先扩容把链打散，不着急树化
            为什么？链长到 8 往往是容量太小 / hash 分布差导致的，扩容更便宜；
            容量到 64 还有 8 长链，大概率是 hash 极端碰撞，才值得付红黑树的结构成本。
            退化阈值 UNTREEIFY_THRESHOLD = 6：删节点后树太短就退回链表（留 2 个缓冲防抖动）。

            tryPresize 的一个细节（源码 + JDK 21 实测）：
            treeifyBin 发现 table < 64 时调 tryPresize(n << 1)，例如 16 → 传入 32；
            tryPresize 算目标 c = tableSizeFor(32 + 16 + 1) = 64；
            但 transfer 每次只能翻一倍，且循环条件是 sizeCtl（= 0.75n，扩容阈值）≥ c，
            于是 16→32→64→128 连翻三次才停。
            结论：扩容目标对齐的是“阈值”而不是“容量本身”，所以最终跳到 128 而不是 64。
            """;

    String mdSize = """
            size() 为什么“不精确”：它根本不维护一个全局计数，而是 LongAdder 同款思路：
            - baseCount：无竞争时直接 CAS 累加
            - CounterCell[]：CAS 失败（说明有人在同时计数）就把增量记到自己的格子里
            - size() = baseCount + 所有格子求和：读的瞬间可能有线程正在加，所以是弱一致的瞬时值
            本质：用“读的时候现加”换“写的时候不互相踩”，高并发纯计数的最优解。
            """;

    String mdWeakConsistency = """
            弱一致性（Weakly Consistent）三连：
            1. get 全程无锁：Node.val / Node.next 是 volatile，tabAt 是 volatile 读 → 读不加锁，写不阻塞读
            2. 迭代器不抛 ConcurrentModificationException：遍历开始后别人的修改“可能看到也可能看不到”
               （HashMap 是 fail-fast，CHM 是 fail-weak）
            3. computeIfAbsent 计算进行中，同 key 的 get 立刻返回 null（ReservationNode 占位桩不存业务数据）
            代价：任何时刻读到的都不是“全局一致快照”；收益：读写互不阻塞，吞吐最大化。
            """;

    String mdNull = """
            为什么 key / value 都禁止 null？
            单线程 HashMap：get(k) == null 可以再 containsKey(k) 区分“不存在”还是“值就是 null”。
            并发下这个补丁失效：containsKey 和 get 两次调用之间，别的线程可能已经 put / remove，
            你永远无法确定 null 到底是哪种意思。与其留一个语义黑洞，不如直接 NPE，把问题暴露在写入时。
            """;

    String mdComposite = """
            复合操作的原子性（最容易踩的坑）：
            - “if (!map.containsKey(k)) map.put(k, v)” 不是原子的：检查和行动之间别人可以插队
              → 重复计算 / 后写覆盖先写（数据“丢了”）
            - computeIfAbsent 把“检查 + 计算 + 写入”绑定成桶级原子操作：桶空时先 CAS 放一个
              ReservationNode 占位，再执行你的函数，完成后占位换成真节点，后来者撞到占位符只能等
            - 代价一：函数里干重活会一直占着这个桶；代价二：函数里递归改同一个桶
              → JDK 9+ 检测到 ReservationNode 直接抛 IllegalStateException("Recursive update")
              （JDK 8 没有这个检测，会真的死锁 —— 升级 JDK 救过很多线上事故）
            """;

    /** 所有实例 hashCode 相同、equals 不同 → 永远落同一个桶（树化 / 桶级竞争实验用） */
    private record CollideKey(String id) {
        @Override
        public int hashCode() {
            return 0x0101;
        }
    }

    private static final Class<?> NODE_CLASS;

    static {
        try {
            NODE_CLASS = Class.forName("java.util.concurrent.ConcurrentHashMap$Node");
        } catch (ClassNotFoundException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    // ==================== 实验 1：spread 扰动 ====================

    /**
     * 容量 16 时索引只看低 4 位。两个 hash 只在“第 17 位”上不同、低位全同：
     * 不扰动 → 撞进同一个桶；spread 把高 16 位折下来异或进低位 → 撞车被拆开。
     */
    @Test
    void testSpreadSavesHighBitCollisions() throws Exception {
        Method spread = ConcurrentHashMap.class.getDeclaredMethod("spread", int.class);
        spread.setAccessible(true);

        int h1 = 0;
        int h2 = 1 << 16;
        int n = 16;

        int s1 = (int) spread.invoke(null, h1);
        int s2 = (int) spread.invoke(null, h2);

        System.out.printf("hash = %#010x / %#010x（只差高位，低 16 位全同）%n", h1, h2);
        System.out.printf("裸定位 (h & (n-1))：%d / %d → 撞进同一个桶%n", h1 & (n - 1), h2 & (n - 1));
        System.out.printf("扰动后 spread(h) = %#010x / %#010x → 定位 %d / %d → 被拆开%n",
                s1, s2, s1 & (n - 1), s2 & (n - 1));

        assertEquals(h1 & (n - 1), h2 & (n - 1), "不扰动时只差高位的 hash 会撞车");
        assertNotEquals(s1 & (n - 1), s2 & (n - 1), "spread 把高位混进低位，撞车被拆开");
    }

    // ==================== 实验 2/3：树化的双重门槛 ====================

    /**
     * new ConcurrentHashMap<>(8) → 第一次 put 后 table.length = 16。
     * 一路塞“同 hash key”，观察：链长到 8 时 table 还不到 64 → 先扩容；
     * 容量到 64 后链长再达标 → 才真正转成 TreeBin（红黑树）。
     */
    @Test
    void testTreeifyWaitsUntilTableReaches64() throws Exception {
        ConcurrentHashMap<CollideKey, Integer> map = new ConcurrentHashMap<>(8);
        System.out.println("初始：" + binState(map));

        for (int i = 1; i <= 10; i++) {
            map.put(new CollideKey("k" + i), i);
            System.out.printf("放入第 %2d 个同 hash key：%s%n", i, binState(map));
        }

        Object[] table = table(map);
        assertTrue(table.length >= 64, "链长到 8 但容量不够：先扩容，不是先树化");
        assertEquals("TreeBin", firstBin(table).getClass().getSimpleName(), "容量够之后，才真正转红黑树");
        assertEquals(10, map.size());
        System.out.println("→ 深挖：treeifyBin 调 tryPresize(16<<1=32)，目标 c=tableSizeFor(32+16+1)=64；"
                + "但 transfer 每次只能翻倍、循环条件是 sizeCtl(0.75n) ≥ c，"
                + "于是 16→32→64→128 连翻三倍才停 —— 本机 JDK 21 实测 table=" + table.length);
    }

    /**
     * new ConcurrentHashMap<>(32) → tableSizeFor(32 + 16 + 1) = 64，开局容量就够：
     * 同样 8 个冲突 key，这次不扩容、直接长树 —— 证明“树化看的是容量不是链长一个条件”。
     */
    @Test
    void testTreeifyImmediatelyWhenTableAlready64() throws Exception {
        ConcurrentHashMap<CollideKey, Integer> map = new ConcurrentHashMap<>(32);
        System.out.println("初始：" + binState(map));

        for (int i = 1; i <= 9; i++) {
            map.put(new CollideKey("k" + i), i);
            System.out.printf("放入第 %2d 个同 hash key：%s%n", i, binState(map));
        }

        Object[] table = table(map);
        assertEquals(64, table.length, "容量本来就够，不会为了树化再扩容");
        assertEquals("TreeBin", firstBin(table).getClass().getSimpleName(), "链长到 8 直接转红黑树");
        assertEquals(9, map.size());
    }

    // ==================== 实验 4：size() 的 LongAdder 思想 ====================

    /**
     * 8 个线程各塞 2 万个 key，结束后反射拆开计数器：
     * size() == baseCount + 所有 CounterCell 之和 —— 计数被“打散”到了多个格子里。
     */
    @Test
    void testSizeIsLongAdderStyle() throws Exception {
        int threads = 8, per = 20_000;
        ConcurrentHashMap<String, Integer> map = new ConcurrentHashMap<>(1 << 17);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);

        for (int t = 0; t < threads; t++) {
            int tid = t;
            new Thread(() -> {
                try {
                    start.await();
                    for (int i = 0; i < per; i++) {
                        map.put("t" + tid + "-" + i, i);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            }, "counter-" + tid).start();
        }
        start.countDown();
        assertTrue(done.await(30, TimeUnit.SECONDS));

        long base = baseCount(map);
        long[] cellInfo = counterCellsInfo(map);
        long total = base + cellInfo[0];

        System.out.printf("size()=%d = baseCount(%d) + CounterCell 格子求和(%d，活跃格子 %d 个)%n",
                map.size(), base, cellInfo[0], cellInfo[1]);
        System.out.println("→ 没有全局计数变量，size() 是读的时候现场拼出来的（LongAdder 同款思路）");

        assertEquals((long) threads * per, map.size());
        assertEquals((long) threads * per, total, "安静后 baseCount + 格子总和应精确等于元素数");
    }

    // ==================== 实验 5：get 无锁 / 不被写阻塞 ====================

    /**
     * computeIfAbsent 正在跑一个 300ms 的昂贵函数（此时桶里是 ReservationNode 占位桩）：
     * 同 key 的 get 立刻返回 null —— 没等锁、也没读到半成品，这就是“读不阻塞但弱一致”。
     */
    @Test
    void testGetNeverBlocksDuringCompute() throws Exception {
        ConcurrentHashMap<String, Integer> map = new ConcurrentHashMap<>();

        Thread worker = new Thread(() ->
                map.computeIfAbsent("config", k -> {
                    sleep(300);   // 模拟一次昂贵的初始化
                    return 42;
                }), "compute-worker");
        worker.start();
        sleep(50);   // 确保计算已经开跑

        long t0 = System.nanoTime();
        Integer v = map.get("config");
        long costMs = (System.nanoTime() - t0) / 1_000_000;

        System.out.printf("计算进行中 get 同一个 key：立刻返回 %s，耗时 %d ms（没等那 300ms）%n", v, costMs);
        assertNull(v, "计算没完成前 get 读到 null：读不阻塞，但读不到半成品（弱一致）");
        assertTrue(costMs < 200, "get 是无锁读，不应该被 computeIfAbsent 的计算卡住");

        worker.join(1000);
        assertEquals(42, map.get("config"));
    }

    /**
     * 迭代器遍历到一半时并发 put / remove：HashMap 会抛 ConcurrentModificationException，
     * CHM 不抛 —— 这就是 fail-weak。新加的 b* 能不能被看到，取决于遍历进度，无保证。
     */
    @Test
    void testWeakConsistentIterator() {
        ConcurrentHashMap<String, Integer> map = new ConcurrentHashMap<>();
        for (int i = 0; i < 10; i++) {
            map.put("a" + i, i);
        }

        Iterator<String> it = map.keySet().iterator();
        it.next();
        it.next();
        it.next();   // 先消费 3 个

        for (int i = 0; i < 10; i++) {
            map.put("b" + i, i);   // 迭代进行中疯狂修改
        }
        map.remove("a0");

        int seen = 3;
        try {
            while (it.hasNext()) {
                it.next();
                seen++;
            }
        } catch (Exception e) {
            fail("弱一致迭代器不该抛异常，却抛了：" + e);
        }
        System.out.println("迭代中并发修改：没抛 CME，迭代器总共看到 " + seen + "/19 个元素（新 b* 是否可见全凭进度）");
        assertTrue(seen >= 10 && seen <= 19, "弱一致：至少能看完遍历开始时已有的，新元素不保证");
    }

    // ==================== 实验 6：null 的二义性 ====================

    @Test
    void testNullKeyAndValueForbidden() {
        ConcurrentHashMap<String, Integer> map = new ConcurrentHashMap<>();

        assertThrows(NullPointerException.class, () -> map.put(null, 1));
        assertThrows(NullPointerException.class, () -> map.put("a", null));
        assertThrows(NullPointerException.class, () -> map.get(null));
        assertThrows(NullPointerException.class, () -> map.containsKey(null));
        System.out.println("null key / null value / get(null) / containsKey(null) 全部 NPE（HashMap 只禁 key=null 的部分行为）");
    }

    // ==================== 实验 7：复合操作竞态 ====================

    /**
     * “先检查再写入”的单线程思维：两个线程同时通过 containsKey 检查 → 都去计算 → 都去 put，
     * 后写覆盖先写。用 latch 把窗口人为放大成 100% 复现。
     * 真实事故现场：两个请求同时发现“缓存不存在”，都去查库，先回来的结果被后回来的覆盖。
     */
    @Test
    void testCheckThenActRace() throws Exception {
        ConcurrentHashMap<String, Integer> map = new ConcurrentHashMap<>();
        AtomicInteger computed = new AtomicInteger();
        CountDownLatch bothChecked = new CountDownLatch(2);
        CountDownLatch done = new CountDownLatch(2);

        for (int t = 0; t < 2; t++) {
            new Thread(() -> {
                try {
                    if (!map.containsKey("config")) {           // 检查
                        bothChecked.countDown();
                        bothChecked.await();                    // 放大窗口：两个线程都确认“不存在”
                        map.put("config", computed.incrementAndGet());  // 行动：都来算、都来写
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            }).start();
        }
        assertTrue(done.await(5, TimeUnit.SECONDS));

        System.out.println("containsKey + put 两线程同跑：昂贵计算执行了 " + computed.get()
                + " 次，最终值 " + map.get("config"));
        assertEquals(2, computed.get(), "两个线程都通过了检查 → 都执行了计算");
        assertEquals(2, map.get("config").intValue(), "后写覆盖先写 —— 第一次的结果被顶掉了");
    }

    /** 同样的并发场景换成 computeIfAbsent：昂贵函数只执行一次，两个线程拿到同一个值 */
    @Test
    void testComputeIfAbsentAtomic() throws Exception {
        ConcurrentHashMap<String, Integer> map = new ConcurrentHashMap<>();
        AtomicInteger computed = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(2);
        int[] results = new int[2];

        for (int t = 0; t < 2; t++) {
            int tid = t;
            new Thread(() -> {
                try {
                    start.await();
                    results[tid] = map.computeIfAbsent("config", k -> {
                        computed.incrementAndGet();
                        sleep(200);   // 模拟昂贵计算，放大并发窗口
                        return 42;
                    });
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            }).start();
        }
        start.countDown();
        assertTrue(done.await(5, TimeUnit.SECONDS));

        System.out.println("两个线程同时 computeIfAbsent：昂贵函数只执行了 " + computed.get() + " 次");
        assertEquals(1, computed.get(), "computeIfAbsent 的函数只会被一个线程执行");
        assertEquals(42, map.get("config"));
        assertEquals(42, results[0]);
        assertEquals(42, results[1]);
    }

    /**
     * 经典陷阱：computeIfAbsent 的函数里递归 computeIfAbsent 同一个桶。
     * 桶空时外层先放 ReservationNode 占位 → 内层撞到占位符 →
     * JDK 9+ 直接抛 IllegalStateException("Recursive update")（JDK 8 会死锁）。
     */
    @Test
    void testComputeIfAbsentRecursiveUpdate() {
        ConcurrentHashMap<CollideKey, String> map = new ConcurrentHashMap<>();

        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                map.computeIfAbsent(new CollideKey("A"), k ->
                        map.computeIfAbsent(new CollideKey("B"), k2 -> "inner")));

        System.out.println("递归更新被检测到：" + ex.getMessage());
        assertTrue(map.isEmpty(), "占位符被回滚，map 里什么都没留下");
    }

    // ==================== 反射观察器材 ====================

    private static Object[] table(ConcurrentHashMap<?, ?> map) throws Exception {
        Field f = ConcurrentHashMap.class.getDeclaredField("table");
        f.setAccessible(true);
        return (Object[]) f.get(map);
    }

    private static Object firstBin(Object[] table) {
        for (Object bin : table) {
            if (bin != null) {
                return bin;
            }
        }
        return null;
    }

    /** 打印 table 长度 + 唯一非空桶的状态（链长 / 是否 TreeBin） */
    private static String binState(ConcurrentHashMap<?, ?> map) throws Exception {
        Object[] table = table(map);
        if (table == null) {
            return "table 未初始化";
        }
        Object head = firstBin(table);
        if (head == null) {
            return "table.length=" + table.length + "（空表）";
        }
        String kind = head.getClass().getSimpleName();
        if ("TreeBin".equals(kind)) {
            return "table.length=" + table.length + "，桶头=TreeBin（已转红黑树）";
        }
        Field nextField = NODE_CLASS.getDeclaredField("next");
        nextField.setAccessible(true);
        int len = 0;
        for (Object n = head; n != null; n = (Object) nextField.get(n)) {
            len++;
        }
        return "table.length=" + table.length + "，桶头=Node，链长=" + len;
    }

    private static long baseCount(ConcurrentHashMap<?, ?> map) throws Exception {
        Field f = ConcurrentHashMap.class.getDeclaredField("baseCount");
        f.setAccessible(true);
        return f.getLong(map);
    }

    /** @return [0] = 所有活跃 CounterCell 的 value 之和，[1] = 活跃格子数 */
    private static long[] counterCellsInfo(ConcurrentHashMap<?, ?> map) throws Exception {
        Field cellsField = ConcurrentHashMap.class.getDeclaredField("counterCells");
        cellsField.setAccessible(true);
        Object cells = cellsField.get(map);
        long sum = 0, active = 0;
        if (cells != null) {
            Field valueField = cells.getClass().getComponentType().getDeclaredField("value");
            valueField.setAccessible(true);
            for (int i = 0; i < Array.getLength(cells); i++) {
                Object cell = Array.get(cells, i);
                if (cell != null) {
                    active++;
                    sum += valueField.getLong(cell);
                }
            }
        }
        return new long[]{sum, active};
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}