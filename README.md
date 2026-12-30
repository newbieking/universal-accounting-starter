# Universal Accounting Starter

模块化、渐进式、去业务化的通用账务 Spring Boot 3 Starter 套件（Java 17 + Spring JDBC + PostgreSQL）。

## 模块结构（Pack 0 ~ Pack 3）

| 模块 | 层级 | 核心职责 | 适用接入场景 |
| :--- | :--- | :--- | :--- |
| `accounting-bom` | BOM | 统一依赖版本管理 | 所有接入方先 `import` |
| `accounting-core` | Pack 0 | `Money` 值对象、`BizContext`、幂等引擎、单号 SPI、Outbox 事件总线 | 必选底座（自动传递引入） |
| `accounting-payment-starter` | Pack 1 | `acc_payment_receipt`、`PaymentChannelAdapter` SPI、收付/原路退款 API | 极简 C 端电商仅引此包 |
| `accounting-writeoff-starter` | Pack 2 | 蓝/红字账单、多口袋防套现账户、多对多核销与行级红冲拆退、零漂移视图 | 组合支付电商 / SaaS 计费 |
| `accounting-gl-starter` | Pack 3 | 订阅 Outbox 事件、规则引擎、复式总账凭证与期间关账 | 企业级业财一体中台 |
| `accounting-samples` | 示例与 E2E | `sample-minimal-ecommerce`（仅 Pack 0+1）与 `sample-full-accounting`（全链路 Pack 0~3 + Testcontainers） | 接入参考与回归验证 |

## 宿主应用按需接入

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>io.github.newbieking.accounting</groupId>
            <artifactId>accounting-bom</artifactId>
            <version>0.1.0-SNAPSHOT</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<!-- 极简 C 端只引 Pack 1 -->
<dependency>
    <groupId>io.github.newbieking.accounting</groupId>
    <artifactId>accounting-payment-starter</artifactId>
</dependency>

<!-- 组合支付 / SaaS 引 Pack 2（自动传递 Pack 1 + Pack 0） -->
<dependency>
    <groupId>io.github.newbieking.accounting</groupId>
    <artifactId>accounting-writeoff-starter</artifactId>
</dependency>
```

## Flyway DDL 路径隔离

每个 Pack 维护独立目录与版本号段，避免与宿主应用冲突（可通过 `AccountingMigrationLocations.discoverPresentLocations()` 自动发现已引入的 Pack）：
- Pack 0: `classpath:db/migration/accounting_core` (`V100__core_init.sql`)
- Pack 1: `classpath:db/migration/accounting_payment` (`V200__payment_init.sql`)
- Pack 2: `classpath:db/migration/accounting_writeoff` (`V300__writeoff_init.sql`)
- Pack 3: `classpath:db/migration/accounting_gl` (`V400__gl_init.sql`)

## 配置开关（`application.yml`）

```yaml
accounting:
  default-currency: CNY
  payment:
    enabled: true
  writeoff:
    enabled: true
  gl:
    enabled: false # 按需开启复式总账与期间关账
```

## 本地构建与测试

```bash
mvn clean test
mvn clean install
```
