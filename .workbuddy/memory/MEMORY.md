# code-tracker 项目笔记

## 技术栈
- Java 21 + Spring Boot 3.4.5，Maven 多模块（父 pom `com.tracker:code-tracker`，revision 1.0.0-SNAPSHOT）
- 关键依赖：MyBatis-Plus 3.5.12（+join、dynamic-datasource、generator）、auto-table 自动建表、sa-token 1.44.0 认证、Redisson、MinIO、EasyExcel、easy-trans、Knife4j/SpringDoc、Elasticsearch 8.15 + IK/拼音、Canal 1.1.8、Spring AI 1.0.1 (Ollama)

## 模块结构
- `framework`：公共层（Result/PageResult/BaseDO、GlobalExceptionHandler、MinioUtil、MyBatisPlus 配置、SpringDoc 分组构建）
- `system`：RBAC 后台（User/Role/Menu/Dept/Dict/DictType/UserRole/RoleMenu 全套 controller/service/entity），AuthController 登录注册
- `es`：文章搜索模块（ArticleDO/WordDO、CanalClientService 监听 binlog 同步 article_index、ElasticSearchServiceImpl 分词+拼音+高亮+多条件查询、游标分页全量同步）
- `ai`：Spring AI Ollama 演示（ChatClient/ChatModel 两种调用方式，qwen3:4b，localhost:11434）
- `demo`：用户自己的学习实验模块（骨架 2026-12-16 搭好，限流和 gRPC 实现由用户自己写）：config/DemoWebConfig（Swagger 分组）+ DemoThreadPoolConfig（cpuPool=N+1/CallerRuns、ioPool=2N~4N/Abort 两个示例 Bean）+ concurrent/ThreadPoolCaseController（5 个案例接口已实测通过：/demo/thread/config、pool/observe、pool/rejection、virtual、completable，返回值带 explain 讲解）；ratelimit/grpc 只有 package-info 占位；pom 已配 grpc 1.66.0 + protobuf 3.25.5 + protobuf-maven-plugin（proto 放 src/main/proto/）
- 坑：sa-token 1.44 的 @SaIgnore 加在类上不生效，必须加在方法上（ai 模块即方法级写法）；TaskStop 杀 mvnw 会残留 java 子进程占 8080，需 Get-NetTCPConnection 找 PID 手杀
- `server`：启动模块 TrackerServerApplication，端口 8080，@ComponentScan("com.tracker.*")，文档 /doc.html

## 注意点
- es 模块已接入父 pom（2026-12-16），canal.* 与 spring.elasticsearch.uris 配置已补到 server 的 application.yml（NAS）和 application-dev.yml（本地 localhost:9200 / canal 127.0.0.1:11111，subscribe=code-tracker\\.t_article）。ES/Canal 服务本体需自行部署
- 配置双 profile：application.yml 指向 NAS（nas.hery.cloud 的 MySQL/Redis/MinIO，MySQL 密码为空），application-dev.yml 指向本地 localhost（root/123456）
- MySQL 表前缀 t_，逻辑删除字段 deleted，主键 ASSIGN_ID；auto-table 包路径 com.tracker.*.models.entity
- minio：nas.hery.cloud:9000，bucket code-tracker

## 环境
- 启动类在 server 模块；接口文档 http://localhost:8080/doc.html
- **Redis**：用户自建 k8s 集群（SSH k8s@192.168.200.10/k8s，主机 k8s-master，节点 200.11/12/13）`search-develop` 命名空间的 Redis Cluster（单主 redis-cluster-0 在 k8s-node2，无副本无密码），NodePort 31000，announce 192.168.200.12:31000。配置 spring.data.redis.cluster.nodes=[200.10/11/12/13]:31000，Redisson 实测连上
- **MySQL**：新部署在 k8s `search-develop/mysql` StatefulSet（mysql:8.0，root/123456，库 code-tracker 已建，binlog ROW 已开供 Canal 用），NodePort 30306，url=192.168.200.10:30306
- **ES**：k8s `search-develop/elasticsearch-master`（8.5.1 无认证），NodePort 31778
- 三个 profile 配置（application.yml 与 application-dev.yml）已全部指向上述 k8s 中间件；nas.hery.cloud 域名已失效弃用
- Canal 服务尚未部署（canal.host=127.0.0.1:11111 占位，连不上不影响启动）；MinIO 仍指向失效域名 nas.hery.cloud:9000，文件上传功能不可用，待迁移
- 应用已于 2026-12-16 实测启动成功：auto-table 自动建了 10 张表（含 t_article/t_word），78 个 API 注册
- pom 修正：es 模块接入父 pom；spring-boot-maven-plugin 从父 pom 移到 server 模块（库模块不做 repackage，否则 install 报 Unable to find main class）；新增 flatten-maven-plugin（${revision} 版本必需，否则本地仓库模块 pom 解析失败）
- ⚠️ 命令行启动：先 `mvnw clean install -DskipTests` 再在根目录 `mvnw -pl server spring-boot:run`，或进 server 目录跑；直接 `spring-boot:run` 会打到父 pom 报找不到主类
