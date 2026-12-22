# ConcurrentHashMap 学习笔记：第六课至第八课

> 学习范围：JDK 8+ `ConcurrentHashMap` 的 `put()` / `putVal()` 插入流程。  
> 本文覆盖：空桶 CAS 插入、非空桶 `synchronized` 控制、链表遍历与 Key 更新/尾插。

---

## 一、先建立整体认识：put() 做了什么

日常调用：

```java
map.put(key, value);
```

JDK 8 中，`put()` 会委托给 `putVal()`：

```java
public V put(K key, V value) {
    return putVal(key, value, false);
}
```

`putVal()` 根据目标桶的状态，采用不同的并发控制方式：

1. `table` 尚未初始化：调用 `initTable()`。
2. 目标桶为空：使用 CAS 将新节点放入数组槽位。
3. 目标桶非空：使用该桶头节点 `f` 作为监视器，进入 `synchronized (f)`，再处理链表或红黑树。
4. Key 已存在：更新已有节点的 Value（普通 `put` 会覆盖旧值）。
5. Key 不存在：在链表场景下，将新节点连接到链表尾部。

本阶段重点学习了第 2、3、4、5 点中的链表路径；红黑树路径和扩容路径暂未展开。

---

## 二、第六课：目标桶为空时，使用 CAS 插入

### 2.1 判断目标桶是否为空

`putVal()` 会先计算扰动后的哈希值，再根据数组长度计算下标：

```java
int hash = spread(key.hashCode());
int i = (n - 1) & hash;
```

其中：

- `spread()`：对 `key.hashCode()` 做哈希扰动。
- `(n - 1) & hash`：计算数组下标，`n` 是数组长度。
- `tabAt(tab, i)`：读取数组 `tab` 的第 `i` 个槽位。

空桶判断可以概括为：

```java
Node<K,V> f = tabAt(tab, i);

if (f == null) {
    // 尝试 CAS 插入
}
```

### 2.2 CAS 插入的含义

核心逻辑：

```java
if (casTabAt(tab, i, null,
        new Node<K,V>(hash, key, value, null))) {
    break;
}
```

可以理解为：

```text
CAS(table[i], null, newNode)
```

含义：只有当 `table[i]` 当前仍然为 `null` 时，才把它原子地更新为新节点。

这里的 CAS 操作对象是数组中的一个槽位 `table[i]`，不是整个数组。

### 2.3 两个线程竞争同一个空桶

初始状态：

```text
table[5] = null
```

线程 A 和线程 B 都读取到 `table[5] == null`，并分别尝试插入：

```text
线程 A：CAS(table[5], null, appleNode)
线程 B：CAS(table[5], null, bananaNode)
```

假设线程 A 先成功：

```text
table[5]：null -> appleNode
```

线程 B 随后执行 CAS 时，发现实际值已经不是 `null`，因此 CAS 失败。线程 B 不会覆盖线程 A 的节点，而是回到 `putVal()` 外层循环，重新读取并判断这个桶。此时桶已非空，线程 B 会进入非空桶处理路径。

### 2.4 两个线程操作不同桶

例如：

```text
线程 A：CAS(table[5],  null, nodeA)
线程 B：CAS(table[10], null, nodeB)
```

两个 CAS 修改的是不同数组槽位，没有因为同一槽位而产生竞争，因此可以并发进行。

### 2.5 为什么空桶使用 CAS

空桶没有现成的头节点对象可作为桶级锁。直接对数组槽位执行 CAS，可以原子地完成“空槽位 -> 新节点”的竞争过程，也避免为了插入一个空桶节点而锁住整个数组。

---

## 三、第七课：非空桶使用 synchronized(f)

### 3.1 f 是什么

当目标桶非空时：

```java
Node<K,V> f = tabAt(tab, i);
```

`f` 是当前桶的头节点，也就是数组槽位中保存的第一个节点。

例如：

```text
table[5]
   |
   v
 appleNode  <- f
   |
   v
 orangeNode
   |
  null
```

### 3.2 为什么锁 f

非空桶的链表或红黑树结构可能被多个线程同时修改，因此需要互斥保护。JDK 8 使用：

```java
synchronized (f) {
    // 处理当前桶中的链表或红黑树
}
```

锁住的是对象 `f` 对应的监视器，而不是整个 `ConcurrentHashMap`，也不是整个 `table` 数组。

### 3.3 同一个桶的两个线程

如果两个线程读取到的桶头节点是同一个对象：

```text
线程 A 的 f ----+
                +----> appleNode
线程 B 的 f ----+
```

那么它们执行 `synchronized(f)` 时竞争的是同一个监视器：

- 一个线程先获得锁并修改桶内结构。
- 另一个线程等待该监视器释放。
- 前一个线程释放锁后，后一个线程才能进入临界区。

因此，对同一个桶的受保护修改会被串行协调。

### 3.4 不同桶的两个线程

假设：

```text
table[5]  -> appleNode
table[10] -> bananaNode
```

如果两个桶的头节点对象不同：

```java
appleNode != bananaNode
```

那么：

```java
synchronized (appleNode) { ... }
synchronized (bananaNode) { ... }
```

使用的是不同监视器，通常可以并发执行。

这就是桶级锁相较于对整个 `table` 加锁的优势：不同桶之间不需要仅仅因为共享一个数组而竞争同一把锁。

### 3.5 为什么不锁整个 table

如果写成：

```java
synchronized (table) {
    // 修改某个桶
}
```

所有操作这个数组的线程都会竞争同一个监视器，即使它们修改的是不同桶，也会产生不必要的串行化。

使用 `synchronized(f)` 可以将互斥范围缩小到当前桶对应的头节点对象。

### 3.6 获得锁后为什么还要检查一次

源码中的关键结构：

```java
synchronized (f) {
    if (tabAt(tab, i) == f) {
        // 修改桶
    }
}
```

原因是：**读取桶头节点和获取该节点的锁不是一个原子操作。**

在当前线程读取到 `f` 后、真正获得 `f` 的监视器前，其他线程可能已经改变了 `table[i]` 的内容，例如扩容迁移改变了该槽位。

所以进入同步块后，需要再次确认：

```java
tabAt(tab, i) == f
```

只有数组当前槽位仍然指向之前读取的同一个头节点对象，才继续按当前桶结构操作。否则不能继续使用可能已经过期的 `f`，而应回到外层逻辑重新判断。

---

## 四、第八课：链表中查找 Key、更新 Value 或尾部插入

以下只讨论桶内是链表的情况，红黑树分支暂不涉及。

### 4.1 链表示例

假设：

```text
table[5]
   |
   v
 apple  -> 100
   |
   v
 orange -> 300
   |
  null
```

现在执行：

```java
map.put("banana", 200);
```

如果 `banana` 也映射到桶 5，就需要遍历当前链表，判断 Key 是否已经存在。

### 4.2 如何判断 Key 相同

核心判断逻辑可以简化为：

```java
if (e.hash == hash &&
        ((ek = e.key) == key || key.equals(ek))) {
    // 找到相同 Key
}
```

判断分两层：

1. 先比较扰动后的 `hash` 是否相同。
2. 哈希值相同后，再比较 Key：对象引用相同（`==`），或者逻辑相等（`equals()`）。

**哈希值相同不代表 Key 一定相同。** 不同 Key 可能发生哈希冲突，因此还需要 `equals()` 判断。

例如：

```java
String key1 = new String("apple");
String key2 = new String("apple");

System.out.println(key1 == key2);      // false
System.out.println(key1.equals(key2)); // true
```

两个 String 对象不是同一个对象，但逻辑上相等，因此属于相同的 Map Key。

### 4.3 Key 已存在：更新 Value

普通 `put()` 调用：

```java
putVal(key, value, false);
```

`onlyIfAbsent` 为 `false`，表示允许覆盖旧值。

当找到相同 Key 时，逻辑可以简化为：

```java
oldVal = e.val;
if (!onlyIfAbsent) {
    e.val = value;
}
```

例如：

```java
map.put("apple", 100);
map.put("apple", 500);
```

结果仍然只有一个 `apple` 节点，其 Value 更新为 `500`，不会额外创建第二个 `apple` 节点。

### 4.4 Key 不存在：链表尾插

如果遍历到链表末尾，发现 `e.next == null`，则创建新节点并连接到末尾：

```java
pred.next = new Node<>(hash, key, value, null);
```

例如插入 `banana` 后：

```text
apple  -> 100
   |
   v
orange -> 300
   |
   v
banana -> 200
   |
  null
```

该链表修改发生在 `synchronized(f)` 保护的桶级临界区内。

---

## 五、三个知识点的对比

| 场景 | 关键方法/机制 | 作用 |
|---|---|---|
| 数组槽位为空 | `casTabAt(tab, i, null, node)` | 原子地竞争空槽位 |
| 数组槽位非空 | `synchronized(f)` | 互斥保护桶内结构修改 |
| 进入同步块后 | `tabAt(tab, i) == f` | 验证桶头节点仍然有效 |
| 链表中找到相同 Key | `hash` + `==` / `equals()` | 定位已有映射 |
| 找到相同 Key | 更新 `e.val` | 覆盖旧 Value，不创建重复节点 |
| 遍历到链表尾部 | `pred.next = new Node(...)` | 将新节点连接到链表末尾 |

### 需要特别区分的两个 CAS

前面学过的初始化 CAS 与本节空桶 CAS 操作对象不同：

| 场景 | CAS 操作的位置 | 目的 |
|---|---|---|
| `initTable()` | `sizeCtl` | 竞争底层数组初始化资格 |
| 空桶插入 | `table[i]` | 竞争指定数组槽位的插入资格 |

---

## 六、核心流程图

```text
map.put(key, value)
        |
        v
      putVal()
        |
        v
   计算 hash 和数组下标
        |
        v
   读取 table[i]
        |
   +----+----------------+
   |                     |
   v                     v
桶为空                 桶非空
   |                     |
   v                     v
CAS(table[i],       synchronized(f)
    null, node)          |
   |                     v
   |              再检查 table[i] == f
   |                     |
   |                     v
   |                遍历链表
   |                     |
   |              +------+------+
   |              |             |
   |              v             v
   |           Key 存在       Key 不存在
   |              |             |
   |              v             v
   |          更新 Value      链表尾插
   |              |             |
   +--------------+-------------+
                  |
                  v
              完成本次处理
```

说明：CAS 失败、桶头校验失败等情况会回到外层循环重新检查；完整源码还包括红黑树、扩容协助、计数等分支，本文暂不展开。

---

## 七、JUnit 5 验证：已有 Key 更新，不增加节点数量

下面的测试验证链表场景中的基本 Map 语义：相同 Key 再次 `put()` 会更新 Value，映射数量不会增加。

```java
import org.junit.jupiter.api.Test;

import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConcurrentHashMapPutUpdateTest {

    @Test
    void testUpdateExistingKey() {
        ConcurrentHashMap<String, Integer> map =
                new ConcurrentHashMap<>();

        map.put(new String("apple"), 100);
        map.put("orange", 300);

        // 新建 String 对象，但 equals() 结果相同
        map.put(new String("apple"), 500);

        assertEquals(2, map.size());
        assertEquals(500, map.get("apple"));
        assertEquals(300, map.get("orange"));
    }
}
```

注意：这个测试验证的是 `ConcurrentHashMap` 对外表现出的语义，不保证运行时一定形成指定的链表结构。要观察特定桶的内部结构，需要结合调试器和指定的哈希冲突 Key。

---

## 八、本阶段需要记住的结论

1. `put()` 实际委托给 `putVal()`。
2. 空桶插入通过 CAS 原子地将数组槽位从 `null` 更新为新节点。
3. CAS 失败后不会覆盖其他线程的数据，而是重新检查桶状态。
4. 非空桶通过 `synchronized(f)` 保护桶内链表或红黑树的修改。
5. `f` 是当前桶的头节点；不同桶通常使用不同的头节点监视器，因此可以并发处理。
6. 进入同步块后还要验证 `tabAt(tab, i) == f`，避免继续操作已经变化的桶。
7. 链表中先比较 hash，再使用 `==` 或 `equals()` 判断 Key 是否相同。
8. Key 已存在时更新 Value；Key 不存在时，在链表尾部插入新节点。

## 九、下一步学习内容

下一节建议学习：**链表尾插后的 `binCount` 计数，以及 ConcurrentHashMap 什么时候尝试将链表树化。**

重点会分析：

- `binCount` 如何统计链表节点遍历数量。
- `TREEIFY_THRESHOLD = 8` 的含义。
- 为什么容量小于 64 时优先扩容，而不是树化。
- 树化判断与实际树化之间的关系。
