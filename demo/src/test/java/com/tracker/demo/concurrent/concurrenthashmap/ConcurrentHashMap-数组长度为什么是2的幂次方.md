# ConcurrentHashMap：为什么数组长度必须是 2 的幂次方？

> 本文基于 JDK 8+ 的 `ConcurrentHashMap` 下标计算方式，重点解释为什么底层数组长度需要保持为 2 的幂次方。

## 1. 先回顾数组下标计算公式

JDK 8+ 的 `ConcurrentHashMap` 使用下面的方式计算数组下标：

```java
int index = (table.length - 1) & hash;
```

其中：

- `table.length`：底层数组的长度。
- `hash`：经过扰动处理后的哈希值。
- `&`：按位与运算。

在 `ConcurrentHashMap` 中，普通节点的扰动哈希值会被处理为非负数，因此这里可以用位运算得到合法的数组下标。

## 2. 数组长度为 16 时会发生什么？

假设数组长度为 16：

```java
int tableLength = 16;
int mask = tableLength - 1; // 15
```

十进制 15 的二进制是：

```text
15 = 0000 1111
```

假设扰动后的 `hash` 为：

```text
hash = 0001 1010
```

计算按位与：

```text
        0001 1010   hash
    &   0000 1111   mask（16 - 1）
    ------------------------
        0000 1010
```

得到：

```text
index = 10
```

因为掩码 `0000 1111` 的低 4 位全部是 1，所以计算结果保留了 `hash` 的低 4 位。结果范围一定是 `0 ~ 15`，正好对应长度为 16 的数组下标。

## 3. 数组长度为 10 时会发生什么？

现在假设数组长度是 10：

```java
int tableLength = 10;
int mask = tableLength - 1; // 9
```

注意区分：

- `10` 的二进制是 `1010`。
- 真正参与按位与运算的是 `10 - 1 = 9`。
- `9` 的二进制是 `1001`。

因此掩码是：

```text
mask = 0000 1001
```

按位与规则是：

- 掩码某一位是 `0`，结果对应位一定是 `0`。
- 掩码某一位是 `1`，结果对应位才可能保留 `hash` 的对应位。

由于 `0000 1001` 中间两位是 `0`，结果中间两位永远为 `0`。低 4 位只可能形成以下四种结果：

| hash 的低 4 位 | 与 `1001` 按位与 | 十进制结果 |
|---|---|---:|
| `0000` | `0000` | 0 |
| `0001` | `0001` | 1 |
| `0010` | `0000` | 0 |
| `0011` | `0001` | 1 |
| `0100` | `0000` | 0 |
| `0101` | `0001` | 1 |
| `1000` | `1000` | 8 |
| `1001` | `1001` | 9 |
| `1111` | `1001` | 9 |

所以 `hash & 9` 只能得到：

```text
0、1、8、9
```

长度为 10 的数组实际下标应当是 `0 ~ 9`，但使用 `hash & (10 - 1)` 无法得到 `2 ~ 7`。这意味着数组中的一部分位置永远无法通过这种计算方式访问。

> 这里的数组长度 10 是用于解释位运算问题的反例。`ConcurrentHashMap` 自身会把内部数组容量调整为 2 的幂次方，不会按长度 10 直接创建底层 table。

## 4. 为什么 2 的幂次方可以避免这个问题？

观察下面的数值：

| 数组长度 | 数组长度 - 1 | 二进制 |
|---:|---:|---|
| 2 | 1 | `0000 0001` |
| 4 | 3 | `0000 0011` |
| 8 | 7 | `0000 0111` |
| 16 | 15 | `0000 1111` |
| 32 | 31 | `0001 1111` |
| 64 | 63 | `0011 1111` |

当数组长度是 `2^n` 时：

```text
2^n - 1
```

的二进制低 `n` 位全部为 `1`，更高位全部为 `0`。

因此：

```java
index = hash & (tableLength - 1);
```

可以保留 `hash` 的低 `n` 位，结果范围为：

```text
0 ~ (2^n - 1)
```

这正好覆盖长度为 `2^n` 的数组的全部下标范围。

## 5. 为什么 `&` 可以代替 `%`？

当数组长度为 `2^n`，并且 `hash` 是非负整数时：

```java
hash & (tableLength - 1)
```

与下面的计算结果相同：

```java
hash % tableLength
```

例如，数组长度为 16，`hash` 为 26：

```text
26 % 16 = 10

26 & 15
= 0001 1010
  & 0000 1111
  -----------
    0000 1010
= 10
```

所以两种方式都得到下标 10。

使用 `&` 的优点是可以通过简单的位运算完成下标计算，避免一般的取余运算路径。

## 6. JUnit 5 验证代码

下面的测试可以直接放入支持 JUnit 5 的 Java 项目中运行。

```java
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConcurrentHashMapCapacityTest {

    @Test
    void powerOfTwoCapacity_bitAndEqualsModulo() {
        int tableLength = 16;

        for (int hash = 0; hash < 100; hash++) {
            int indexByAnd = hash & (tableLength - 1);
            int indexByModulo = hash % tableLength;

            assertEquals(indexByModulo, indexByAnd);
        }

        System.out.println("长度为 16：& 和 % 的计算结果一致");
    }

    @Test
    void nonPowerOfTwoCapacity_bitAndCannotReachEveryIndex() {
        int tableLength = 10;
        Set<Integer> indexes = new HashSet<>();

        for (int hash = 0; hash < 100; hash++) {
            int index = hash & (tableLength - 1);
            indexes.add(index);
        }

        System.out.println("长度为 10，& 能计算出的下标：" + indexes);

        assertEquals(Set.of(0, 1, 8, 9), indexes);
    }
}
```

预期输出（集合元素的打印顺序可能不同）：

```text
长度为 16：& 和 % 的计算结果一致
长度为 10，& 能计算出的下标：[0, 1, 8, 9]
```

## 7. 本节结论

1. `ConcurrentHashMap` 使用 `hash & (table.length - 1)` 计算数组下标。
2. 当数组长度为 2 的幂次方时，`table.length - 1` 的低位全部是 `1`，可以通过按位与保留哈希值的低位。
3. 数组长度不是 2 的幂次方时，掩码中可能出现内部的 `0`，导致部分数组下标无法通过该公式得到。
4. 对非负 `hash` 而言，数组长度为 2 的幂次方时，`hash & (length - 1)` 等价于 `hash % length`。
5. 因此，`ConcurrentHashMap` 的内部 table 容量会维持为 2 的幂次方。

## 8. 自测题

**问题：** 如果数组长度是 32，那么 `table.length - 1` 的二进制是什么？

```text
32 - 1 = 31
31 的二进制 = 0001 1111
```

**问题：** 为什么数组长度为 10 时，`hash & 9` 只能得到 `0、1、8、9`？

**答案：** 因为 `9` 的二进制是 `1001`。按位与时，掩码中值为 `0` 的位会让结果对应位固定为 `0`，因此结果只能是 `0000、0001、1000、1001`，即十进制的 `0、1、8、9`。
