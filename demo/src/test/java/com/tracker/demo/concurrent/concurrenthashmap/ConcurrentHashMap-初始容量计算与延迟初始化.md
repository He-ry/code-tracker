# ConcurrentHashMap：初始容量计算与延迟初始化

> 学习范围：JDK 8 的 `ConcurrentHashMap(int initialCapacity)` 构造方法、`tableSizeFor()` 和 `initTable()`。
>
> 本节只讨论初始容量如何换算，以及底层数组何时创建；暂不展开 `putVal()` 的并发插入流程。

## 1. `new ConcurrentHashMap<>(20)` 中的 20 是什么？

```java
ConcurrentHashMap<String, Integer> map =
        new ConcurrentHashMap<>(20);
```

这里的 `20` 是构造方法接收的初始容量参数，不是底层 `table` 数组长度。

JDK 8 会根据这个参数计算一个合适的数组容量，并把结果暂存在 `sizeCtl` 中。底层数组不会在这个构造方法中立即创建。

## 2. JDK 8 构造方法的核心代码

JDK 8 的实现可以概括为：

```java
public ConcurrentHashMap(int initialCapacity) {
    if (initialCapacity < 0)
        throw new IllegalArgumentException();

    int cap = ((initialCapacity >= (MAXIMUM_CAPACITY >>> 1)) ?
            MAXIMUM_CAPACITY :
            tableSizeFor(initialCapacity
                    + (initialCapacity >>> 1) + 1));

    this.sizeCtl = cap;
}
```

本节重点关注：

```java
initialCapacity + (initialCapacity >>> 1) + 1
```

其中 `initialCapacity >>> 1` 对非负整数相当于除以 2 并向下取整。

这个计算会为默认约 0.75 的装载阈值预留空间，再通过 `tableSizeFor()` 把结果调整为 2 的幂次方。它不是简单地把传入值直接向上取整。

## 3. 手动计算：`initialCapacity = 20`

第一步：计算右移 1 位。

```java
20 >>> 1 // 结果为 10
```

第二步：计算中间值。

```text
20 + 10 + 1 = 31
```

第三步：调用 `tableSizeFor(31)`。

底层数组长度需要是 2 的幂次方，因此选择大于或等于 31 的最小 2 的幂次方：

```text
1、2、4、8、16、32、64、...
                  ^
                  31 向上调整为 32
```

所以：

```text
new ConcurrentHashMap<>(20)

预期初始化数组容量 = 32
```

**注意：32 是预期创建的数组长度，不代表构造方法执行完毕时数组已经存在。**

## 4. `tableSizeFor()` 做了什么？

JDK 8 的核心实现：

```java
private static final int tableSizeFor(int c) {
    int n = c - 1;

    n |= n >>> 1;
    n |= n >>> 2;
    n |= n >>> 4;
    n |= n >>> 8;
    n |= n >>> 16;

    return (n < 0) ? 1 :
            (n >= MAXIMUM_CAPACITY) ? MAXIMUM_CAPACITY :
            n + 1;
}
```

它的目标是：把正整数 `c` 调整为大于或等于 `c` 的最小 2 的幂次方；如果超过最大容量，则限制为 `MAXIMUM_CAPACITY`。

### 4.1 用 17 演示位运算

```text
c = 17
n = c - 1 = 16

16 的二进制（只展示低 8 位）：
0001 0000
```

连续执行右移和按位或，让最高位的 `1` 向右扩散：

```text
初始 n：       0001 0000
扩散后：       0001 1111
最后 n + 1：   0010 0000
```

结果：

```text
tableSizeFor(17) = 32
```

为什么先做 `c - 1`？

为了让输入本身已经是 2 的幂次方时，结果仍然是它本身。例如：

```text
tableSizeFor(16) = 16
```

如果不先减 1，位扩散后再加 1，就可能把 16 错误地调整成 32。

### 4.2 常见输入结果

以下是 JDK 8 `ConcurrentHashMap(int initialCapacity)` 的容量换算结果：

| 传入的 initialCapacity | 中间计算值 `c = initialCapacity + (initialCapacity >>> 1) + 1` | 预期数组容量 |
|---:|---:|---:|
| 1 | 2 | 2 |
| 5 | 8 | 8 |
| 10 | 16 | 16 |
| 16 | 25 | 32 |
| 20 | 31 | 32 |
| 50 | 76 | 128 |

可以看到，`initialCapacity = 16` 时，中间值是 25，最终容量是 32。这是因为构造方法在容量换算时考虑了装载阈值，而不是只做简单的 2 的幂次方取整。

## 5. 延迟初始化：构造方法不会立即创建 `table`

执行：

```java
ConcurrentHashMap<String, Integer> map =
        new ConcurrentHashMap<>(20);
```

JDK 8 构造方法会计算出容量 32，并将其记录到 `sizeCtl`：

```text
table   = null
sizeCtl = 32
```

第一次执行插入操作时：

```java
map.put("apple", 100);
```

如果 `table` 还没有初始化，`put()` 内部会触发 `initTable()`，创建真正的数组。

简化后的过程：

```text
执行 new ConcurrentHashMap<>(20)
              |
              v
计算初始容量：32
              |
              v
保存 sizeCtl = 32
              |
              v
        table 仍为 null
              |
       第一次执行 put()
              |
              v
          initTable()
              |
              v
       创建 Node[32]
              |
              v
       table.length = 32
       sizeCtl = 24
```

初始化完成后，JDK 8 使用下面的计算设置下一次扩容阈值：

```java
sizeCtl = n - (n >>> 2);
```

当 `n = 32` 时：

```text
32 - (32 >>> 2)
= 32 - 8
= 24
```

因此初始化完成后：

```text
table.length = 32
sizeCtl       = 24
```

这里的 `24` 是扩容阈值，对应数组容量的 75%。它不是当前 Map 中已经存储的元素数量。

## 6. JUnit 5 验证代码

下面的测试复现 JDK 8 的容量换算逻辑。`tableSizeFor()` 是测试代码中的辅助方法，并非通过公开 API 调用 ConcurrentHashMap 的私有方法。

```java
import org.junit.jupiter.api.Test;

import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConcurrentHashMapCapacityTest {

    private static final int MAXIMUM_CAPACITY = 1 << 30;

    @Test
    void testInitialCapacity20() {
        int initialCapacity = 20;

        // 对应 JDK 8 构造方法中的中间容量计算
        int c = initialCapacity
                + (initialCapacity >>> 1) + 1;

        // 对应 JDK 8 的 tableSizeFor 逻辑
        int expectedTableCapacity = tableSizeFor(c);

        System.out.println("initialCapacity = " + initialCapacity);
        System.out.println("中间计算值 c = " + c);
        System.out.println("预期数组容量 = " + expectedTableCapacity);

        assertEquals(31, c);
        assertEquals(32, expectedTableCapacity);

        // 正常创建并使用 ConcurrentHashMap
        ConcurrentHashMap<String, Integer> map =
                new ConcurrentHashMap<>(initialCapacity);

        map.put("apple", 100);
        assertEquals(100, map.get("apple"));
    }

    /**
     * 复现 JDK 8 ConcurrentHashMap 的 tableSizeFor 计算逻辑。
     */
    private static int tableSizeFor(int c) {
        int n = c - 1;

        n |= n >>> 1;
        n |= n >>> 2;
        n |= n >>> 4;
        n |= n >>> 8;
        n |= n >>> 16;

        return (n < 0) ? 1 :
                (n >= MAXIMUM_CAPACITY) ? MAXIMUM_CAPACITY :
                n + 1;
    }
}
```

预期输出：

```text
initialCapacity = 20
中间计算值 c = 31
预期数组容量 = 32
```

这个测试验证的是容量换算公式。由于 `table` 是 ConcurrentHashMap 的私有字段，测试没有通过反射读取它；实际数组初始化时机可从 JDK 8 的 `initTable()` 源码确认。

## 7. 本节总结

记住下面四个结论即可：

1. `initialCapacity` 是构造方法的初始容量参数，不等于底层数组长度。
2. JDK 8 的 `ConcurrentHashMap(int)` 会先计算 `initialCapacity + (initialCapacity >>> 1) + 1`。
3. `tableSizeFor()` 将计算结果调整为 2 的幂次方，并受最大容量限制。
4. `ConcurrentHashMap` 使用延迟初始化：构造时设置 `sizeCtl`，第一次插入时才通过 `initTable()` 创建 `table`。

### 自测题

```java
ConcurrentHashMap<String, Integer> map =
        new ConcurrentHashMap<>(20);
```

1. 中间计算值是多少？
2. `tableSizeFor()` 最终返回多少？
3. 构造方法执行完毕后，`table` 是否已经创建？
4. 数组初始化完成后，`sizeCtl` 的值是多少？

参考答案：

```text
1. 31
2. 32
3. 没有，第一次插入时才初始化
4. 24
```

## 8. 源码参考

- [OpenJDK 8u ConcurrentHashMap.java](https://github.com/openjdk/jdk8u/blob/master/jdk/src/share/classes/java/util/concurrent/ConcurrentHashMap.java)

建议重点查看以下位置：

- `ConcurrentHashMap(int initialCapacity)`：初始容量换算。
- `tableSizeFor(int c)`：向上调整为 2 的幂次方。
- `initTable()`：真正创建底层数组，并设置扩容阈值。
