/**
 * 多线程与线程池学习包。
 * <p>
 * 练手建议：
 * <ul>
 *   <li>手写 ThreadPoolExecutor（core=2/max=4/queue=2），接口采样 getActiveCount()/getQueue().size()，
 *       观察"核心线程 -> 排队 -> 扩容到 max -> 拒绝策略"的完整流程</li>
 *   <li>四种拒绝策略（Abort/CallerRuns/Discard/DiscardOldest）对比，重点体会 CallerRuns 的反压效果</li>
 *   <li>Java 21 虚拟线程（Thread.ofVirtual()）与平台线程池的吞吐对比</li>
 *   <li>CompletableFuture 编排：supplyAsync / thenCombine / allOf</li>
 * </ul>
 * 注意：包名保持 com.tracker.demo.concurrent，server 启动类的 @ComponentScan("com.tracker.*") 会自动扫到；
 * 接口免登录调试需在 Controller 上加 @SaIgnore（参考 ai 模块 OllamaChatModelController）。
 */
package com.tracker.demo.concurrent;
