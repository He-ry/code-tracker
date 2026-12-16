/**
 * gRPC 学习包。
 * <p>
 * 环境已就绪：demo/pom.xml 里已配好 grpc 依赖和 protobuf-maven-plugin，
 * proto 文件放在 src/main/proto/*.proto，mvn 编译时会自动生成代码到
 * target/generated-sources（消息类 + GreeterGrpc 桩）。
 * <p>
 * 练手建议：
 * <ul>
 *   <li>先写一个最简 proto：SayHello 一元调用（request -> response）</li>
 *   <li>服务端：ServerBuilder.forPort(9090).addService(...).start()，
 *       建议做成 @Component 的 @PostConstruct 启动、@PreDestroy 关闭</li>
 *   <li>客户端：ManagedChannel + blockingStub（同步）与 asyncStub（异步回调/流）各调一次</li>
 *   <li>withDeadlineAfter 超时控制：服务端 sleep 超过 deadline，捕获 StatusRuntimeException 观察 DEADLINE_EXCEEDED</li>
 *   <li>进阶：server streaming（returns stream），体会四种通信模式的差异</li>
 * </ul>
 */
package com.tracker.demo.grpc;
