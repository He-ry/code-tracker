package com.tracker.demo.concurrent;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@SpringBootTest(classes = ThreadPoolCaseControllerTest.class)
class ThreadPoolCaseControllerTest {


    ExecutorService executor = Executors.newFixedThreadPool(10);

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void completable() {
        CompletableFuture<String> userFuture = CompletableFuture.supplyAsync(() -> {
            sleep(100);
            return "用户信息";
        }, Executors.newFixedThreadPool(10));
        String join = userFuture.join();
        System.out.println("res:" +  join);

        CompletableFuture<Void> noReturn =  CompletableFuture.runAsync(() -> {
            sleep(100);
        }, Executors.newFixedThreadPool(10));
        noReturn.join();

    }

    /*
    thenApply()：获取上一个任务的结果，并转换结果
     */
    @Test
    void thenApplyTest() {
        CompletableFuture<String> future =
                CompletableFuture.supplyAsync(() -> {
                    System.out.println("查询用户信息");
                    return "张三";
                }).thenApply(name -> {
                    System.out.println("处理用户名称");
                    return name + "-VIP";
                });

        System.out.println(future.join());
    }

    @Test
    void thenAcceptTest() {
        // 消费结果但不返回业务结果
        CompletableFuture<Void> future =
                CompletableFuture.supplyAsync(() -> "张三").thenAccept(name -> {
                    System.out.println("用户名称：" + name);
                });
    }

    @Test
    void thenRun() {
        // thenRun()：上一个任务完成后执行，不关心结果
        CompletableFuture<Void> future =
                CompletableFuture.supplyAsync(() -> {
                    System.out.println("查询用户");
                    return "张三";
                }).thenRun(() -> {
                    System.out.println("执行后续操作");
                });

        future.join();
    }

    @Test
    void thenCombineTest() {
        // 两个任务并行执行，最后合并结果

        CompletableFuture<String> userFuture =
                CompletableFuture.supplyAsync(() -> {
                    sleep(1000);
                    return "用户画像";
                }, executor);

        CompletableFuture<String> productFuture =
                CompletableFuture.supplyAsync(() -> {
                    sleep(2000);
                    return "商品信息";
                }, executor);

        CompletableFuture<String> resultFuture =
                userFuture.thenCombine(productFuture, (user, product) -> {
                    return user + "+" + product;
                });

        System.out.println(resultFuture.join());

        executor.shutdown();
    }

    @Test
    void thenComposeTest() {
        // 第二个任务依赖第一个任务的结果
        CompletableFuture<String> future =
                CompletableFuture.supplyAsync(() -> {
                    return "用户ID:1001";
                }).thenCompose(user -> {
                    return CompletableFuture.supplyAsync(() -> {
                        return user + "，所属部门:技术部";
                    });
                });

        System.out.println(future.join());
    }

    @Test
    void offAllTest() {
        CompletableFuture<Void> f1 =
                CompletableFuture.runAsync(() -> sleep(1000));

        CompletableFuture<Void> f2 =
                CompletableFuture.runAsync(() -> sleep(2000));

        CompletableFuture<Void> f3 =
                CompletableFuture.runAsync(() -> sleep(3000));

        CompletableFuture<Void> all =
                CompletableFuture.allOf(f1, f2, f3);

        all.join();

        System.out.println("全部任务完成");
    }

    @Test
    void offAnyTest() {
        CompletableFuture<String> f1 =
                CompletableFuture.supplyAsync(() -> {
                    sleep(3000);
                    return "ES结果";
                });

        CompletableFuture<String> f2 =
                CompletableFuture.supplyAsync(() -> {
                    sleep(1000);
                    return "Redis结果";
                });

        CompletableFuture<Object> any =
                CompletableFuture.anyOf(f1, f2);

        System.out.println(any.join());
    }

    @Test
    void  exceptionallyTest() {
        CompletableFuture<String> future =
                CompletableFuture.supplyAsync(() -> {
                    int a = 10 / 0;
                    return "成功";
                }).exceptionally(ex -> {
                    System.out.println("发生异常：" + ex.getMessage());
                    return "默认结果";
                });

        System.out.println(future.join());
    }
}