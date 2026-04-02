# 阶段任务 1：基础脚手架与配置文件实现计划

## 一、现有代码分析

项目当前使用 Forge 模版代码，包含：

- [`NotExpensive.java`](not-expensive/src/main/java/cn/soul2/not_expensive/NotExpensive.java) - 主类，包含示例注册代码
- [`Config.java`](not-expensive/src/main/java/cn/soul2/not_expensive/Config.java) - 示例配置类，需要完全重写

## 二、配置类设计

### 2.1 配置项结构

```mermaid
graph TD
    A[NotExpensiveConfig] --> B[MAX_LEVEL]
    A --> C[权重系数配置]
    A --> D[材质权重映射表]
    
    C --> C1[materialWeight - 材质权重系数]
    C --> C2[durabilityWeight - 耐久增量权重系数]
    C --> C3[enchantmentWeight - 附魔强度权重系数]
    
    D --> D1[netherite = 1.0]
    D --> D2[diamond = 0.7]
    D --> D3[iron = 0.4]
    D --> D4[stone = 0.2]
    D --> D5[wood = 0.1]
    D --> D6[其他材质默认值]
```

### 2.2 配置项详细说明

| 配置项                      | 类型                  | 默认值 | 说明              |
|--------------------------|---------------------|-----|-----------------|
| `maxLevel`               | int                 | 41  | 消耗等级上限，用于最终经验计算 |
| `materialWeightRatio`    | double              | 0.3 | 材质权重比例系数        |
| `durabilityWeightRatio`  | double              | 0.3 | 耐久增量权重比例系数      |
| `enchantmentWeightRatio` | double              | 0.4 | 附魔强度权重比例系数      |
| `materialWeights`        | Map<String, Double> | 见下表 | 各材质的权重映射        |

### 2.3 材质权重映射表默认值

| 材质 ID     | 权重值 |
|-----------|-----|
| netherite | 1.0 |
| diamond   | 0.7 |
| gold      | 0.3 |
| iron      | 0.4 |
| stone     | 0.2 |
| wood      | 0.1 |
| leather   | 0.1 |
| chain     | 0.3 |

## 三、文件结构规划

```
not-expensive/src/main/java/cn/soul2/not_expensive/
├── NotExpensive.java          # 主类（重构）
├── NotExpensiveConfig.java    # 新配置类（重写 Config.java）
└── event/
    └── AnvilEventHandler.java # 铁砧事件处理器
```

## 四、实现步骤

### 步骤 1：重写配置类 NotExpensiveConfig

将现有 `Config.java` 重命名为 `NotExpensiveConfig.java` 并完全重写，包含：

- 使用 `ForgeConfigSpec.Builder` 构建配置规范
- 定义 `maxLevel` 配置项
- 定义三个权重比例系数配置项
- 定义材质权重映射表（使用 `defineList` 实现动态 Map）
- 实现 `@Mod.EventBusSubscriber` 监听配置加载事件
- 提供静态方法获取配置值

### 步骤 2：重构主类 NotExpensive

- 移除示例代码（BLOCKS、ITEMS、CREATIVE_MODE_TABS 等）
- 保留必要的日志记录器
- 注册新配置类到 `ModLoadingContext`
- 注册 `AnvilEventHandler` 到 Forge 事件总线

### 步骤 3：创建 AnvilEventHandler

- 创建空的事件监听类
- 添加 `@SubscribeEvent` 注解的 `onAnvilUpdate` 方法
- 注册到 `MinecraftForge.EVENT_BUS`

## 五、配置文件生成路径

游戏启动后，配置文件将生成于：

```
<游戏目录>/config/not_expensive-common.toml
```

配置文件示例内容：

```toml
# Not Expensive Configuration

# Maximum experience level cost for anvil operations
# Range: 1 ~ 1000
maxLevel = 41

# Weight ratio for material tier in cost calculation
# Range: 0.0 ~ 1.0
materialWeightRatio = 0.3

# Weight ratio for durability restoration in cost calculation  
# Range: 0.0 ~ 1.0
durabilityWeightRatio = 0.3

# Weight ratio for enchantment strength in cost calculation
# Range: 0.0 ~ 1.0
enchantmentWeightRatio = 0.4

# Material tier weights for cost calculation
# Format: material_name=weight
[[materialWeights]]
material = "netherite"
weight = 1.0

[[materialWeights]]
material = "diamond"
weight = 0.7

# ... 其他材质配置
```

## 六、代码实现要点

### 6.1 材质权重映射表实现方案

由于 Forge Config 不直接支持 Map 类型，采用以下方案：

1. 使用 `defineList` 存储格式为 `material=weight` 的字符串列表
2. 在配置加载时解析为 `Map<String, Double>`
3. 提供默认值列表

### 6.2 权重系数归一化

三个权重比例系数建议在配置中约束总和为 1.0，但不在代码中强制要求，允许用户自定义调整。

### 6.3 兼容性考虑

- 材质权重映射表支持自定义材质 ID，兼容其他 Mod 添加的工具
- 提供默认值回退机制，未知材质使用默认权重 0.5

## 七、待确认事项

1. 是否需要添加配置项验证逻辑（如权重系数总和检查）？
2. 材质权重映射表是否需要支持运行时动态添加？
3. 是否需要客户端配置（如 UI 显示选项）？
