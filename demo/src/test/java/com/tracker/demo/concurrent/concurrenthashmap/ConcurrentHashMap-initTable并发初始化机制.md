# ConcurrentHashMap：initTable() 并发初始化机制

> 学习范围：JDK 8+ 的 `ConcurrentHashMap`。本节只讨论底层数组的首次初始化，不展开 `putVal()`、扩容和桶级锁。

## 1. 本节要解决的问题

假设多个线程同时向一个尚未初始化的 `ConcurrentHashMap` 写入数据：

```java
ConcurrentHashMap<String, Integer> map =
        new ConcurrentHashMap<>(20);

// 线程 A
map.put("apple", 100);

// 线程 B
map.put("banana", 200);
```

两个线程都可能发现底层数组 `table == null`，进而尝试初始化数组。

需要解决的问题是：**如何保证多个线程并发初始化时，最终只有一个线程负责创建并发布底层数组，其他线程能够使用这个数组？**

JDK 8 的核心方案是：使用 `sizeCtl` 表示初始化状态，使用 CAS 竞争初始化资格。

## 2. 初始化前的状态

例如：

```java
ConcurrentHashMap<String, Integer> map =
        new ConcurrentHashMap<>(20);
```

在 JDK 8 的实现中，构造方法会计算出预期数组容量，但不会立即创建数组。此时可以理解为：

```text
table   = null
sizeCtl = 32
```

这里：

- `table == null`：底层数组尚未初始化。
- `sizeCtl == 32`：记录初始化时准备创建的数组容量。

注意：`sizeCtl` 是一个多用途控制字段，它的含义会随着 Map 的生命周期变化。本节先关注初始化阶段。

## 3. sizeCtl 在初始化阶段的含义

| 状态 | 含义 |
|---|---|
| `sizeCtl == 0` | 尚未初始化，采用默认初始容量 |
| `sizeCtl > 0` | 尚未初始化时，表示准备初始化的数组容量 |
| `sizeCtl == -1` | 某个线程正在执行初始化 |
| 初始化完成后的正数 | 下一次扩容相关的阈值；通常约为数组容量的 75% |

例如，预期数组长度为 32：

```text
初始化前：table = null,    sizeCtl = 32
初始化中：table = null,    sizeCtl = -1
初始化后：table = Node[32], sizeCtl = 24
```

计算初始化后的阈值：

```java
32 - (32 >>> 2)
= 32 - 8
= 24
```

## 4. CAS 如何竞争初始化资格

CAS（Compare-And-Set / Compare-And-Swap）可以抽象成：

```text
CAS(内存位置, 期望值, 新值)
```

它会原子地比较内存中的当前值与期望值：

- 如果相等，就把当前值更新为新值，操作成功。
- 如果不相等，不修改当前值，操作失败。

`initTable()` 使用 CAS 将 `sizeCtl` 从当前预期值改为 `-1`：

```java
U.compareAndSwapInt(this, SIZECTL, sc, -1)
```

其中：

| 参数 | 含义 |
|---|---|
| `this` | 当前 `ConcurrentHashMap` 实例 |
| `SIZECTL` | `sizeCtl` 字段在对象中的偏移量 |
| `sc` | CAS 期望看到的旧值 |
| `-1` | 成功后写入的新值，表示正在初始化 |

**CAS 成功的线程获得初始化资格；CAS 失败的线程不能创建自己的数组。**

## 5. 两个线程同时初始化的完整过程

假设开始时：

```text
table   = null
sizeCtl = 32
```

### 第一步：线程 A 和线程 B 都发现 table 尚未初始化

```text
线程 A：发现 table == null
线程 B：发现 table == null
```

因此二者都进入 `initTable()` 的初始化循环。

### 第二步：线程 A 先通过 CAS

线程 A 执行：

```java
CAS(sizeCtl, 32, -1);
```

CAS 成功：

```text
sizeCtl：32 -> -1
```

线程 A 获得初始化资格。

### 第三步：线程 B 的 CAS 失败

线程 B 也尝试：

```java
CAS(sizeCtl, 32, -1);
```

但此时 `sizeCtl` 已经是 `-1`，不再等于期望值 `32`，因此 CAS 失败。

线程 B 回到循环检查，读取到 `sizeCtl < 0`，会执行：

```java
Thread.yield();
```

`yield()` 只是向线程调度器提示：当前线程愿意让出处理器执行机会。它**不保证**一定发生线程切换，也不会像 `wait()` 或 `park()` 那样保证线程进入等待/挂起状态。线程 B 随后会继续循环检查初始化状态。

### 第四步：线程 A 创建并发布数组

线程 A 根据 `sc` 确定数组长度：

```java
int n = (sc > 0) ? sc : DEFAULT_CAPACITY;
```

本例中 `sc == 32`，所以 `n == 32`。接着创建数组并赋值给 `table`：

```java
Node<K,V>[] nt = (Node<K,V>[]) new Node<?, ?>[n];
table = tab = nt;
```

### 第五步：线程 A 恢复 sizeCtl

初始化完成后，计算下一次扩容相关的阈值：

```java
sc = n - (n >>> 2);
```

本例结果为 `24`。随后在 `finally` 中执行：

```java
sizeCtl = sc;
```

最终状态：

```text
table   = Node[32]
sizeCtl = 24
```

### 第六步：线程 B 发现数组已经初始化

线程 B 再次检查 `table`，发现它已经不为 `null`，于是退出初始化循环，使用线程 A 创建的数组。

过程概览：

```text
线程 A                         线程 B
  |                              |
  |---- 发现 table == null ------|
  |                              |
  |---- CAS(32 -> -1)             |
  |     成功                     |---- CAS(32 -> -1)
  |                              |     失败
  |                              |     发现 sizeCtl < 0
  |                              |     Thread.yield()
  |                              |     循环重试
  |---- 创建 Node[32]             |
  |---- 发布 table                |
  |---- sizeCtl = 24              |
  |                              |---- 发现 table != null
  |                              |---- 返回已有数组
```

## 6. JDK 8 的 initTable() 源码

下面是 JDK 8 `ConcurrentHashMap` 中 `initTable()` 的核心实现：

```java
private final Node<K,V>[] initTable() {
    Node<K,V>[] tab;
    int sc;

    while ((tab = table) == null || tab.length == 0) {
        if ((sc = sizeCtl) < 0)
            Thread.yield();
        else if (U.compareAndSwapInt(this, SIZECTL, sc, -1)) {
            try {
                if ((tab = table) == null || tab.length == 0) {
                    int n = (sc > 0) ? sc : DEFAULT_CAPACITY;
                    @SuppressWarnings("unchecked")
                    Node<K,V>[] nt = (Node<K,V>[]) new Node<?, ?>[n];
                    table = tab = nt;
                    sc = n - (n >>> 2);
                }
            } finally {
                sizeCtl = sc;
            }
            break;
        }
    }
    return tab;
}
```

逐段理解：

| 代码 | 作用 |
|---|---|
| `while ((tab = table) == null || tab.length == 0)` | 只要数组还未初始化，就继续检查 |
| `(sc = sizeCtl) < 0` | 负值表示当前有初始化或其他受控操作正在进行；初始化场景下 `-1` 表示正在初始化 |
| `Thread.yield()` | 让当前线程提示调度器可以让出执行机会，然后循环重试 |
| `compareAndSwapInt(this, SIZECTL, sc, -1)` | 原子竞争初始化资格 |
| `new Node<?, ?>[n]` | 真正创建底层数组 |
| `table = tab = nt` | 将数组发布到当前 Map 的 `table` 字段 |
| `finally { sizeCtl = sc; }` | 恢复控制状态，正常初始化完成后 `sc` 是新的扩容阈值 |
| `return tab` | 返回已经初始化的数组 |

## 7. 为什么 table 使用 volatile？

JDK 8 中 `table` 字段声明为：

```java
transient volatile Node<K,V>[] table;
```

`volatile` 在这里主要用于保证数组引用的可见性和发布顺序：初始化线程把新数组赋给 `table` 后，其他线程能够观察到这个引用，并且数组创建前的初始化动作会先于其他线程通过该 `volatile` 引用观察到数组。

注意：`volatile` 修饰的是 `table` 这个数组引用，不是数组中每一个槽位自动变成 `volatile`。数组元素及桶内节点的并发访问还需要依靠 ConcurrentHashMap 的其他并发控制机制。

## 8. Thread.yield()、sleep()、wait() 的区别

| 方法 | 主要行为 | 是否释放对象监视器 |
|---|---|---|
| `Thread.yield()` | 提示调度器当前线程愿意让出执行机会 | 不涉及对象监视器 |
| `Thread.sleep()` | 使当前线程在指定时间内不参与运行 | 不释放已持有的对象监视器 |
| `Object.wait()` | 使线程等待，直到被通知或中断等 | 会释放调用对象的监视器 |

在 `initTable()` 中使用 `yield()`，不代表线程 B 被可靠地阻塞；它会继续循环检查状态。

## 9. 本节结论

1. 构造 `ConcurrentHashMap` 时通常只记录初始容量，底层数组采用延迟初始化。
2. 第一次需要数组的操作会进入 `initTable()`。
3. `sizeCtl` 在初始化前记录容量，初始化过程中用 `-1` 表示正在初始化。
4. 多个线程通过 CAS 竞争把 `sizeCtl` 从预期值改为 `-1`，只有成功者获得初始化资格。
5. 其他线程发现初始化正在进行时执行 `Thread.yield()`，随后循环重试；数组创建完成后，它们会使用已经发布的数组。
6. `table` 使用 `volatile`，用于安全发布数组引用；它并不替代后续桶操作所需的并发控制。

## 10. 自测题

假设初始状态为：

```text
table   = null
sizeCtl = 32
```

线程 A 先执行 CAS，成功将 `sizeCtl` 从 `32` 更新为 `-1`；线程 B 随后执行以 `32` 为期望值的 CAS，结果失败。

请回答：

1. 线程 B 接下来会检查什么条件？
2. 为什么线程 B 不能直接创建另一个 `Node[]`？
3. `Thread.yield()` 是否保证线程 B 一定立即让出 CPU？
4. 初始化完成后，`table` 和 `sizeCtl` 分别是什么？

**参考答案：**

1. 线程 B 会重新检查初始化状态，发现 `sizeCtl < 0`，表示当前有线程正在执行初始化。
2. 如果线程 B 也创建并发布数组，就可能覆盖线程 A 发布的数组，导致不同线程写入的数据落在不同数组中，破坏 Map 的整体状态。因此只能由成功获得初始化资格的线程创建数组。
3. 不保证。`yield()` 只是调度提示。
4. 本例中 `table = Node[32]`，`sizeCtl = 24`。

## 11. 参考源码

- OpenJDK 8u：<https://github.com/openjdk/jdk8u/blob/master/jdk/src/share/classes/java/util/concurrent/ConcurrentHashMap.java>
- 重点检索方法：`initTable()`
