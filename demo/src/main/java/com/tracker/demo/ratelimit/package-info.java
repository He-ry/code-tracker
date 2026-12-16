/**
 * 限流算法学习包。
 * <p>
 * 练手建议（按难度递进，全部手写一遍再看框架）：
 * <ul>
 *   <li>固定窗口计数器：最简单，体会"临界双倍突刺"问题</li>
 *   <li>滑动窗口：Deque 存请求时间戳，解决突刺</li>
 *   <li>漏桶：恒定速率消费，削峰填谷</li>
 *   <li>令牌桶：允许突发，Guava RateLimiter 的原理</li>
 *   <li>进阶：Redis + Lua 脚本实现分布式令牌桶（单 key 操作，k8s 集群模式可用），
 *       体会"Lua 保证多命令原子性"是分布式限流的关键</li>
 * </ul>
 * 都写完再看 Sentinel / Resilience4j，就明白它们封装的是什么了。
 */
package com.tracker.demo.ratelimit;
