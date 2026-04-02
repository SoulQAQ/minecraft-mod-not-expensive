package cn.soul2.not_expensive;

import com.mojang.logging.LogUtils;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import org.slf4j.Logger;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Not Expensive 模组配置类
 * <p>
 * 使用 Forge Config 系统管理所有可配置项，包括：
 * - 消耗等级上限
 * - 三项权重比例系数（材质、耐久、附魔）
 * - 材质权重映射表
 * - 无附魔折扣系数
 * - 多材料惩罚配置
 * - 附魔强度指数
 * </p>
 *
 * @author Soul2
 * @since 1.0.0
 */
@Mod.EventBusSubscriber(modid = NotExpensive.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public class NotExpensiveConfig {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();

    // ==================== 基础配置项定义 ====================

    /**
     * 消耗等级上限
     * 用于最终经验消耗计算：ceil(加权分值 * maxLevel)
     * 默认值 41，用于突破原版 40 级限制
     */
    private static final ForgeConfigSpec.IntValue MAX_LEVEL = BUILDER
            .comment("Maximum experience level cost for anvil operations.",
                    "This is used to break the vanilla 40 level limit.",
                    "Default: 41")
            .defineInRange("maxLevel", 41, 1, 1000);

    /**
     * 材质权重比例系数
     * 用于计算材质对最终消耗的影响
     */
    private static final ForgeConfigSpec.DoubleValue MATERIAL_WEIGHT_RATIO = BUILDER
            .comment("Weight ratio for material tier in cost calculation.",
                    "Will be normalized with other weight ratios during calculation.",
                    "Default: 0.3")
            .defineInRange("materialWeightRatio", 0.3, 0.0, 10.0);

    /**
     * 耐久增量权重比例系数
     * 用于计算耐久修复量对最终消耗的影响
     */
    private static final ForgeConfigSpec.DoubleValue DURABILITY_WEIGHT_RATIO = BUILDER
            .comment("Weight ratio for durability restoration in cost calculation.",
                    "Will be normalized with other weight ratios during calculation.",
                    "Default: 0.3")
            .defineInRange("durabilityWeightRatio", 0.3, 0.0, 10.0);

    /**
     * 附魔强度权重比例系数
     * 用于计算附魔强度对最终消耗的影响
     */
    private static final ForgeConfigSpec.DoubleValue ENCHANTMENT_WEIGHT_RATIO = BUILDER
            .comment("Weight ratio for enchantment strength in cost calculation.",
                    "Will be normalized with other weight ratios during calculation.",
                    "Default: 0.4")
            .defineInRange("enchantmentWeightRatio", 0.4, 0.0, 10.0);

    // ==================== 高级配置项定义 ====================

    /**
     * 无附魔折扣系数
     * 当物品没有任何附魔时，最终经验等级乘以此系数
     */
    private static final ForgeConfigSpec.DoubleValue UNENCHANTED_DISCOUNT = BUILDER
            .comment("Discount multiplier for items without enchantments.",
                    "When the left item has no enchantments, the final cost is multiplied by this value.",
                    "Set to 1.0 to disable the discount.",
                    "Default: 0.6 (40% discount)")
            .defineInRange("unenchantedDiscount", 0.6, 0.0, 1.0);

    /**
     * 每个额外材料增加的等级消耗
     * 当修复需要消耗多个材料时，每多消耗一个材料，最终等级额外增加此值
     */
    private static final ForgeConfigSpec.IntValue PER_MATERIAL_ADDITIONAL_COST = BUILDER
            .comment("Additional level cost per extra material consumed.",
                    "When repairing requires multiple materials, each additional material adds this many levels.",
                    "Set to 0 to disable the penalty.",
                    "Default: 2")
            .defineInRange("perMaterialAdditionalCost", 2, 0, 100);

    /**
     * 附魔强度计算指数
     * 用于非线性附魔强度计算：pow(附魔总数量 + 最高等级, exponent) / 40.0
     */
    private static final ForgeConfigSpec.DoubleValue ENCHANTMENT_EXPONENT = BUILDER
            .comment("Exponent for non-linear enchantment strength calculation.",
                    "Formula: pow(totalEnchantmentCount + maxEnchantmentLevel, exponent) / 40.0",
                    "Higher values make high-level enchantments significantly more expensive.",
                    "Default: 1.5")
            .defineInRange("enchantmentExponent", 1.5, 1.0, 3.0);

    /**
     * 材质权重映射表
     * 格式：material_name=weight
     * 例如：netherite=1.0, diamond=0.7
     */
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> MATERIAL_WEIGHTS = BUILDER
            .comment("Material tier weights for cost calculation.",
                    "Format: material_name=weight",
                    "Unknown materials will use default weight 0.5",
                    "Default values cover common vanilla tool materials")
            .defineListAllowEmpty("materialWeights",
                    List.of(
                            "netherite=1.0",
                            "diamond=0.7",
                            "gold=0.3",
                            "iron=0.4",
                            "stone=0.2",
                            "wood=0.1",
                            "leather=0.1",
                            "chain=0.3"
                    ),
                    NotExpensiveConfig::validateMaterialWeightEntry);

    // 构建配置规范
    static final ForgeConfigSpec SPEC = BUILDER.build();

    // ==================== 缓存的配置值 ====================

    /**
     * 消耗等级上限
     */
    private static int maxLevel;

    /**
     * 原始权重比例系数（配置文件中的值）
     */
    private static double rawMaterialWeightRatio;
    private static double rawDurabilityWeightRatio;
    private static double rawEnchantmentWeightRatio;

    /**
     * 归一化后的权重比例系数（总和为 1.0）
     */
    private static double normalizedMaterialWeightRatio;
    private static double normalizedDurabilityWeightRatio;
    private static double normalizedEnchantmentWeightRatio;

    /**
     * 材质权重映射表
     */
    private static Map<String, Double> materialWeights;

    /**
     * 无附魔折扣系数
     */
    private static double unenchantedDiscount;

    /**
     * 每个额外材料增加的等级消耗
     */
    private static int perMaterialAdditionalCost;

    /**
     * 附魔强度计算指数
     */
    private static double enchantmentExponent;

    /**
     * 默认材质权重（用于未知材质）
     */
    private static final double DEFAULT_MATERIAL_WEIGHT = 0.5;

    // ==================== 验证方法 ====================

    /**
     * 验证材质权重条目格式
     * 格式应为：material_name=weight
     *
     * @param obj 配置条目对象
     * @return 是否有效
     */
    private static boolean validateMaterialWeightEntry(final Object obj) {
        if (!(obj instanceof String entry)) {
            return false;
        }
        int equalSignIndex = entry.indexOf('=');
        if (equalSignIndex <= 0 || equalSignIndex == entry.length() - 1) {
            return false;
        }
        String weightStr = entry.substring(equalSignIndex + 1);
        try {
            double weight = Double.parseDouble(weightStr);
            return weight >= 0.0 && weight <= 10.0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    // ==================== 配置加载事件处理 ====================

    /**
     * 配置加载事件处理器
     * 在配置文件加载或重载时调用
     *
     * @param event 配置事件
     */
    @SubscribeEvent
    static void onLoad(final ModConfigEvent event) {
        // 加载基础配置值
        maxLevel = MAX_LEVEL.get();
        rawMaterialWeightRatio = MATERIAL_WEIGHT_RATIO.get();
        rawDurabilityWeightRatio = DURABILITY_WEIGHT_RATIO.get();
        rawEnchantmentWeightRatio = ENCHANTMENT_WEIGHT_RATIO.get();

        // 加载高级配置值
        unenchantedDiscount = UNENCHANTED_DISCOUNT.get();
        perMaterialAdditionalCost = PER_MATERIAL_ADDITIONAL_COST.get();
        enchantmentExponent = ENCHANTMENT_EXPONENT.get();

        // 执行软归一化
        normalizeWeightRatios();

        // 解析材质权重映射表
        parseMaterialWeights();

        LOGGER.info("Not Expensive config loaded - maxLevel: {}, normalized ratios: material={}, durability={}, enchantment={}",
                maxLevel, normalizedMaterialWeightRatio, normalizedDurabilityWeightRatio, normalizedEnchantmentWeightRatio);
        LOGGER.info("Advanced config - unenchantedDiscount: {}, perMaterialAdditionalCost: {}, enchantmentExponent: {}",
                unenchantedDiscount, perMaterialAdditionalCost, enchantmentExponent);
    }

    /**
     * 执行权重系数软归一化
     * 如果三个权重系数之和不等于 1.0，则按比例重新分配
     */
    private static void normalizeWeightRatios() {
        double total = rawMaterialWeightRatio + rawDurabilityWeightRatio + rawEnchantmentWeightRatio;

        if (total == 0.0) {
            // 避免除以零，使用默认值
            LOGGER.warn("All weight ratios are zero, using default normalized values");
            normalizedMaterialWeightRatio = 0.3;
            normalizedDurabilityWeightRatio = 0.3;
            normalizedEnchantmentWeightRatio = 0.4;
            return;
        }

        if (Math.abs(total - 1.0) < 0.0001) {
            // 已经归一化，直接使用原值
            normalizedMaterialWeightRatio = rawMaterialWeightRatio;
            normalizedDurabilityWeightRatio = rawDurabilityWeightRatio;
            normalizedEnchantmentWeightRatio = rawEnchantmentWeightRatio;
        } else {
            // 需要归一化
            normalizedMaterialWeightRatio = rawMaterialWeightRatio / total;
            normalizedDurabilityWeightRatio = rawDurabilityWeightRatio / total;
            normalizedEnchantmentWeightRatio = rawEnchantmentWeightRatio / total;
            LOGGER.debug("Weight ratios normalized: original total={}, new ratios: material={}, durability={}, enchantment={}",
                    total, normalizedMaterialWeightRatio, normalizedDurabilityWeightRatio, normalizedEnchantmentWeightRatio);
        }
    }

    /**
     * 解析材质权重映射表
     * 将字符串列表转换为 Map，包含容错处理
     */
    private static void parseMaterialWeights() {
        Map<String, Double> weights = new HashMap<>();

        for (String entry : MATERIAL_WEIGHTS.get()) {
            try {
                int equalSignIndex = entry.indexOf('=');
                if (equalSignIndex <= 0 || equalSignIndex == entry.length() - 1) {
                    LOGGER.warn("Invalid material weight entry format (missing '=' or value): {}", entry);
                    continue;
                }

                String material = entry.substring(0, equalSignIndex).trim();
                String weightStr = entry.substring(equalSignIndex + 1).trim();

                if (material.isEmpty()) {
                    LOGGER.warn("Empty material name in weight entry: {}", entry);
                    continue;
                }

                double weight = Double.parseDouble(weightStr);
                if (weight < 0.0 || weight > 10.0) {
                    LOGGER.warn("Material weight out of range [0.0, 10.0]: {}", entry);
                    continue;
                }

                weights.put(material, weight);
            } catch (NumberFormatException e) {
                LOGGER.warn("Invalid weight value in material weight entry: {}", entry);
            }
        }

        materialWeights = Collections.unmodifiableMap(weights);
        LOGGER.debug("Loaded {} material weight entries", materialWeights.size());
    }

    // ==================== 公共访问方法 ====================

    /**
     * 获取消耗等级上限
     *
     * @return 消耗等级上限
     */
    public static int getMaxLevel() {
        return maxLevel;
    }

    /**
     * 获取归一化后的材质权重比例系数
     *
     * @return 归一化后的材质权重比例系数
     */
    public static double getNormalizedMaterialWeightRatio() {
        return normalizedMaterialWeightRatio;
    }

    /**
     * 获取归一化后的耐久增量权重比例系数
     *
     * @return 归一化后的耐久增量权重比例系数
     */
    public static double getNormalizedDurabilityWeightRatio() {
        return normalizedDurabilityWeightRatio;
    }

    /**
     * 获取归一化后的附魔强度权重比例系数
     *
     * @return 归一化后的附魔强度权重比例系数
     */
    public static double getNormalizedEnchantmentWeightRatio() {
        return normalizedEnchantmentWeightRatio;
    }

    /**
     * 获取材质权重
     * 如果材质不在配置列表中，返回默认权重 0.5
     *
     * @param materialName 材质名称
     * @return 材质权重
     */
    public static double getMaterialWeight(String materialName) {
        return materialWeights.getOrDefault(materialName, DEFAULT_MATERIAL_WEIGHT);
    }

    /**
     * 获取所有材质权重映射表
     *
     * @return 不可变的材质权重映射表
     */
    public static Map<String, Double> getAllMaterialWeights() {
        return materialWeights;
    }

    /**
     * 获取默认材质权重
     *
     * @return 默认材质权重值
     */
    public static double getDefaultMaterialWeight() {
        return DEFAULT_MATERIAL_WEIGHT;
    }

    /**
     * 获取无附魔折扣系数
     *
     * @return 无附魔折扣系数
     */
    public static double getUnenchantedDiscount() {
        return unenchantedDiscount;
    }

    /**
     * 获取每个额外材料增加的等级消耗
     *
     * @return 每个额外材料增加的等级消耗
     */
    public static int getPerMaterialAdditionalCost() {
        return perMaterialAdditionalCost;
    }

    /**
     * 获取附魔强度计算指数
     *
     * @return 附魔强度计算指数
     */
    public static double getEnchantmentExponent() {
        return enchantmentExponent;
    }
}
