# ConcurrentHashMap 的数组下标是如何计算的？

> 适用范围：JDK 8 及以上版本的 `java.util.concurrent.ConcurrentHashMap`。本文只讲 Key 如何定位到 `Node[] table` 的数组下标，暂不讨论链表、红黑树、CAS 和锁。

## 1. 先看结论

ConcurrentHashMap 定位数组下标分为两步：

1. **扰动哈希值**：把 `key.hashCode()` 传入 `spread()`，得到扰动后的哈希值。
2. **计算数组下标**：使用 `(table.length - 1) & hash` 定位桶（bucket）。

对应的核心代码：

```java
// JDK 8 ConcurrentHashMap 的核心逻辑
static final int HASH_BITS = 0x7fffffff;

static final int spread(int h) {
    return (h ^ (h >>> 16)) & HASH_BITS;
}

// 假设 tab 是当前 Node[] 数组，n 是 tab.length
int index = (n - 1) & hash;
```

这里要特别注意：第二步里的 `hash` 指的是**已经经过 spread() 扰动后的哈希值**，不是原始的 `key.hashCode()`。

---

## 2. 第一步：获取 Key 的原始 hashCode

先调用 Key 的 `hashCode()` 方法：

```java
String key = "apple";
int h = key.hashCode();
```

`hashCode()` 返回一个 `int`，也就是 32 位整数。不同 Key 可能得到相同的 hashCode；即使 hashCode 不同，最后计算出的数组下标也可能相同。

为了方便手工演算，下面不依赖 `String` 实际计算出的哈希值，而是假设：

```text
h = 0x12345678
```

这是一个十六进制表示的 32 位整数。

---

## 3. 第二步：对 hashCode 进行扰动（spread）

ConcurrentHashMap 的源码：

```java
static final int HASH_BITS = 0x7fffffff;

static final int spread(int h) {
    return (h ^ (h >>> 16)) & HASH_BITS;
}
```

把它拆成三个小步骤。

### 3.1 `h >>> 16`：无符号右移 16 位

`>>>` 是 Java 的**无符号右移**运算符：右移后，左侧空出来的位补 `0`。

假设：

```text
h = 0x12345678
```

按 32 位二进制展开：

```text
h       = 00010010 00110100 01010110 01111000
h >>> 16= 00000000 00000000 00010010 00110100
```

因此：

```text
h >>> 16 = 0x00001234
```

### 3.2 `h ^ (h >>> 16)`：按位异或

`^` 是 Java 的按位异或运算符。每一位相同结果为 `0`，不同结果为 `1`。

```text
    0x12345678
^   0x00001234
--------------
    0x1234444C
```

所以：

```text
h ^ (h >>> 16) = 0x1234444C
```

**为什么要异或？**

后续计算数组下标时，主要由哈希值的低位决定。通过 `h ^ (h >>> 16)`，原始哈希值高 16 位的信息被混合进低 16 位，使高位差异也有机会影响数组下标，帮助改善哈希分布。

### 3.3 `& HASH_BITS`：清除最高位

常量：

```java
HASH_BITS = 0x7fffffff;
```

它的二进制形式为：

```text
01111111 11111111 11111111 11111111
```

与上一步结果进行按位与：

```text
    0x1234444C
&   0x7fffffff
--------------
    0x1234444C
```

本例结果没有变化，因为 `0x1234444C` 的最高位本来就是 `0`。

这个掩码的作用是把结果的最高位清零，使普通节点使用的 hash 值为非负数。ConcurrentHashMap 内部还会使用负数 hash 值标识某些特殊节点状态，例如转发节点等；这里先只理解普通数据节点的哈希计算。

### 3.4 得到扰动后的 hash

本例最终得到：

```text
原始 hashCode：  0x12345678
扰动后的 hash：  0x1234444C
```

---

## 4. 第三步：根据数组长度计算下标

ConcurrentHashMap 使用的核心下标计算公式：

```java
index = (table.length - 1) & hash;
```

假设当前数组长度为 `16`：

```text
table.length = 16

table.length - 1 = 15 = 0x0000000F
```

本例的 `hash` 是已经扰动后的 `0x1234444C`，因此：

```text
    0x1234444C
&   0x0000000F
--------------
    0x0000000C
```

换算成十进制：

```text
index = 12
```

所以这个 Key 会定位到：

```java
table[12]
```

### 4.1 用二进制再看一次

```text
扰动后的 hash：
00010010 00110100 01000100 01001100

数组长度减一（15）：
00000000 00000000 00000000 00001111

按位与：
00000000 00000000 00000000 00001100
```

结果 `00001100` 即十进制的 `12`。

---

## 5. 完整计算流程

```text
Key
 |
 | key.hashCode()
 v
原始 hashCode：0x12345678
 |
 | spread(h) = (h ^ (h >>> 16)) & 0x7fffffff
 v
扰动后的 hash：0x1234444C
 |
 | index = (table.length - 1) & hash
 | 假设 table.length = 16
 v
index = 12
 |
 v
table[12]
```

可以把它记成两个公式：

```java
// 第一步：扰动哈希
int hash = (h ^ (h >>> 16)) & 0x7fffffff;

// 第二步：计算数组下标
int index = (table.length - 1) & hash;
```

---

## 6. 为什么用 `(length - 1) & hash`，而不是 `hash % length`？

ConcurrentHashMap 的 table 数组长度始终保持为 **2 的幂次方**，例如 `16`、`32`、`64`、`128`。

当数组长度是 2 的幂次方时：

```text
length = 16
length - 1 = 15
15 的二进制低位是 1111
```

因此：

```java
(length - 1) & hash
```

可以快速取出 hash 的低若干位，得到 `0` 到 `length - 1` 范围内的下标。

在数学结果上，对于长度为正的 2 的幂次方的数组，按位与掩码可以达到类似取模的定位效果；但位运算通常更直接高效。

**注意：**不是任意数组长度都可以直接使用这个公式。例如长度为 `10` 时，`10 - 1 = 9` 的二进制不是连续低位的 `1`，按位与不能正确替代取模。

---

## 7. 一个容易混淆的地方：原始 hash 和扰动后的 hash

这是手工计算时最容易出错的地方。

假设：

```text
原始 hashCode = 0x12345678
扰动后的 hash = 0x1234444C
数组长度 = 16
```

如果使用**原始 hashCode**直接计算：

```text
0x12345678 & 0x0000000F = 0x00000008 = 8
```

如果使用 ConcurrentHashMap 实际使用的**扰动后 hash**计算：

```text
0x1234444C & 0x0000000F = 0x0000000C = 12
```

因此，本例 ConcurrentHashMap 真正定位到的数组下标是 **12**，不是 8。

记忆方法：

- `key.hashCode()`：原始哈希值。
- `spread(key.hashCode())`：扰动后的哈希值。
- `(n - 1) & hash`：用扰动后的哈希值计算数组下标。

---

## 8. 可运行的 Java 验证代码

下面的代码不依赖 ConcurrentHashMap 内部私有方法，直接按源码公式计算并打印每一步结果。

```java
public class ConcurrentHashMapIndexDemo {

    private static final int HASH_BITS = 0x7fffffff;

    private static int spread(int h) {
        return (h ^ (h >>> 16)) & HASH_BITS;
    }

    public static void main(String[] args) {
        // 假设这是 key.hashCode() 的返回值
        int rawHash = 0x12345678;

        // 假设当前 table 数组长度为 16
        int tableLength = 16;

        // 第一步：计算扰动后的 hash
        int hash = spread(rawHash);

        // 第二步：计算数组下标
        int index = (tableLength - 1) & hash;

        System.out.printf("原始 hashCode：0x%08X%n", rawHash);
        System.out.printf("右移 16 位：  0x%08X%n", rawHash >>> 16);
        System.out.printf("扰动后的 hash：0x%08X%n", hash);
        System.out.printf("数组长度：     %d%n", tableLength);
        System.out.printf("数组下标：     %d%n", index);

        // 对照：如果错误地直接使用原始 hashCode，下标会是 8
        int wrongIndex = (tableLength - 1) & rawHash;
        System.out.printf("直接使用原始 hash 得到的下标：%d%n", wrongIndex);
    }
}
```

预期输出：

```text
原始 hashCode：0x12345678
右移 16 位：  0x00001234
扰动后的 hash：0x1234444C
数组长度：     16
数组下标：     12
直接使用原始 hash 得到的下标：8
```

---

## 9. 本节需要掌握的内容

1. ConcurrentHashMap 先调用 Key 的 `hashCode()`，再通过 `spread()` 对哈希值进行扰动。
2. `h >>> 16` 是无符号右移 16 位；`^` 是按位异或；`&` 是按位与。
3. `HASH_BITS = 0x7fffffff` 用于清除最高位。
4. 数组下标公式是 `(table.length - 1) & hash`，其中 `hash` 是扰动后的哈希值。
5. table 长度保持为 2 的幂次方，因此可以使用位运算计算下标。

**本节先到这里。** 下一步再单独学习：为什么 table 的长度必须是 2 的幂次方，以及这个条件与按位与计算下标之间有什么关系。
