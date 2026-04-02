package cn.soul2.not_expensive.event;

import cn.soul2.not_expensive.NotExpensive;
import cn.soul2.not_expensive.NotExpensiveConfig;
import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.event.AnvilUpdateEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.Map;

/**
 * 铁砧事件处理器
 * <p>
 * 拦截 AnvilUpdateEvent，重写铁砧修复逻辑：
 * - 废弃原版 RepairCost（累计修复次数惩罚）逻辑
 * - 使用线性加权算法计算经验消耗
 * - 移除 "Too Expensive" 限制
 * - 支持材料消耗数量精确计算
 * - 支持无附魔折扣
 * - 支持非线性附魔强度计算
 * - 支持多材料惩罚
 * </p>
 *
 * @author Soul2
 * @since 1.0.0
 */
@Mod.EventBusSubscriber(modid = NotExpensive.MODID)
public class AnvilEventHandler {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * 重命名操作的基础消耗等级
     */
    private static final int RENAME_BASE_COST = 1;

    /**
     * 每个材料恢复的耐久度比例（25%）
     */
    private static final double MATERIAL_REPAIR_RATIO = 0.25;

    /**
     * 相同物品合并时的额外耐久度恢复比例（12%）
     */
    private static final double MERGE_BONUS_RATIO = 0.12;

    /**
     * 附魔强度归一化分母
     */
    private static final double ENCHANTMENT_NORMALIZER = 40.0;

    /**
     * 铁砧更新事件处理器
     * <p>
     * 当玩家在铁砧中放置物品时触发，用于：
     * - 计算修复/合并/重命名的经验消耗
     * - 生成输出物品
     * - 计算材料消耗数量
     * </p>
     *
     * @param event 铁砧更新事件
     */
    @SubscribeEvent
    public static void onAnvilUpdate(AnvilUpdateEvent event) {
        ItemStack leftItem = event.getLeft();
        ItemStack rightItem = event.getRight();
        String newName = event.getName();

        // 左侧物品为空，无法操作
        if (leftItem.isEmpty()) {
            return;
        }

        // 获取左侧物品副本作为输出基础
        ItemStack outputItem = leftItem.copy();

        // 情况 1：仅重命名操作
        if (rightItem.isEmpty() && newName != null && !newName.equals(leftItem.getHoverName().getString())) {
            handleRename(outputItem, newName, event);
            return;
        }

        // 情况 2：右侧物品为空，无操作
        if (rightItem.isEmpty()) {
            return;
        }

        // 情况 3：修复或合并操作
        boolean isRepair = canRepairWithMaterial(leftItem, rightItem);
        boolean isEnchantmentMerge = rightItem.getItem() == Items.ENCHANTED_BOOK && !EnchantmentHelper.getEnchantments(rightItem).isEmpty();
        boolean isSameItemMerge = ItemStack.isSameItemSameTags(leftItem, rightItem) && leftItem.isDamageableItem();

        if (!isRepair && !isEnchantmentMerge && !isSameItemMerge) {
            // 无法进行任何有效操作
            return;
        }

        // 处理修复/合并逻辑
        handleRepairOrMerge(leftItem, rightItem, outputItem, newName, isRepair, isEnchantmentMerge, isSameItemMerge, event);
    }

    /**
     * 处理重命名操作
     *
     * @param outputItem 输出物品
     * @param newName    新名称
     * @param event      铁砧事件
     */
    private static void handleRename(ItemStack outputItem, String newName, AnvilUpdateEvent event) {
        outputItem.setHoverName(net.minecraft.network.chat.Component.literal(newName));

        // 抹除修复惩罚
        clearRepairCost(outputItem);

        event.setOutput(outputItem);
        event.setCost(RENAME_BASE_COST);
    }

    /**
     * 处理修复或合并操作
     *
     * @param leftItem           左侧物品
     * @param rightItem          右侧物品
     * @param outputItem         输出物品
     * @param newName            新名称
     * @param isRepair           是否为材料修复
     * @param isEnchantmentMerge 是否为附魔书合并
     * @param isSameItemMerge    是否为相同物品合并
     * @param event              铁砧事件
     */
    private static void handleRepairOrMerge(ItemStack leftItem, ItemStack rightItem, ItemStack outputItem,
                                            String newName, boolean isRepair, boolean isEnchantmentMerge,
                                            boolean isSameItemMerge, AnvilUpdateEvent event) {
        // 计算材料消耗数量（仅对材料修复有效）
        int materialCost = 0;
        if (isRepair) {
            materialCost = calculateMaterialCost(leftItem, rightItem);
        }

        // 计算各项得分
        double materialScore = calculateMaterialScore(leftItem);
        double durabilityScore = calculateDurabilityScore(leftItem, rightItem, isRepair, isSameItemMerge, materialCost);
        double enchantmentScore = calculateEnchantmentScore(leftItem, rightItem, outputItem, isEnchantmentMerge, isSameItemMerge);

        // 应用加权计算最终得分
        double weightedScore = calculateWeightedScore(materialScore, durabilityScore, enchantmentScore);

        // 检查是否无附魔（用于折扣）
        boolean hasEnchantments = !EnchantmentHelper.getEnchantments(leftItem).isEmpty() ||
                                  (isEnchantmentMerge || isSameItemMerge && !EnchantmentHelper.getEnchantments(rightItem).isEmpty());

        // 计算最终等级消耗
        int finalCost = calculateFinalCost(weightedScore, materialCost, hasEnchantments);

        // 应用重命名
        if (newName != null && !newName.equals(leftItem.getHoverName().getString())) {
            outputItem.setHoverName(net.minecraft.network.chat.Component.literal(newName));
        }

        // 处理耐久度修复
        applyDurabilityRepair(outputItem, rightItem, isRepair, isSameItemMerge, materialCost);

        // 抹除修复惩罚
        clearRepairCost(outputItem);

        // 设置事件结果
        event.setOutput(outputItem);
        event.setCost(finalCost);

        // 设置材料消耗数量（仅对材料修复有效）
        if (isRepair && materialCost > 1) {
            event.setMaterialCost(materialCost);
        }

        LOGGER.debug("Anvil operation - Material: {}, Durability: {}, Enchantment: {}, MaterialCost: {}, Final Cost: {}",
                materialScore, durabilityScore, enchantmentScore, materialCost, finalCost);
    }

    /**
     * 检查是否可以使用材料修复物品
     *
     * @param item     待修复物品
     * @param material 修复材料
     * @return 是否可以修复
     */
    private static boolean canRepairWithMaterial(ItemStack item, ItemStack material) {
        return item.getItem().isValidRepairItem(item, material);
    }

    /**
     * 计算材料消耗数量
     * <p>
     * 根据左侧物品缺损的耐久度计算需要消耗的材料数量。
     * 每个材料恢复 25% 最大耐久度。
     * </p>
     *
     * @param leftItem  左侧物品
     * @param rightItem 右侧物品（修复材料）
     * @return 需要消耗的材料数量
     */
    private static int calculateMaterialCost(ItemStack leftItem, ItemStack rightItem) {
        if (!leftItem.isDamageableItem()) {
            return 1;
        }

        int maxDurability = leftItem.getMaxDamage();
        int currentDamage = leftItem.getDamageValue();
        int missingDurability = currentDamage; // 缺损的耐久度

        if (missingDurability <= 0) {
            return 1; // 没有损坏，至少消耗 1 个材料
        }

        // 每个材料恢复的耐久度
        int repairPerMaterial = (int) (maxDurability * MATERIAL_REPAIR_RATIO);
        if (repairPerMaterial <= 0) {
            repairPerMaterial = 1; // 确保至少恢复 1 点
        }

        // 计算需要的材料数量（向上取整）
        int neededMaterials = (missingDurability + repairPerMaterial - 1) / repairPerMaterial;

        // 限制为右侧物品的实际数量
        int availableMaterials = rightItem.getCount();

        return Math.min(neededMaterials, availableMaterials);
    }

    /**
     * 计算材质得分
     * <p>
     * 根据物品的材质 ID 从配置中获取权重，未知材质默认为 0.5
     * </p>
     *
     * @param itemStack 物品
     * @return 材质得分 (0.0 - 1.0)
     */
    private static double calculateMaterialScore(ItemStack itemStack) {
        String materialId = getMaterialId(itemStack);
        double weight = NotExpensiveConfig.getMaterialWeight(materialId);

        // 归一化到 0-1 范围（假设配置中的权重范围是 0-1）
        return Math.min(1.0, Math.max(0.0, weight));
    }

    /**
     * 获取物品的材质 ID
     * <p>
     * 尝试从物品的 Tier 或 ArmorMaterial 中提取材质名称
     * </p>
     *
     * @param itemStack 物品
     * @return 材质 ID
     */
    private static String getMaterialId(ItemStack itemStack) {
        // 尝试从注册名提取材质
        var item = itemStack.getItem();
        var registryName = ForgeRegistries.ITEMS.getKey(item);
        if (registryName != null) {
            String path = registryName.getPath();

            // 常见材质关键词匹配
            if (path.contains("netherite")) return "netherite";
            if (path.contains("diamond")) return "diamond";
            if (path.contains("gold") || path.contains("golden")) return "gold";
            if (path.contains("iron")) return "iron";
            if (path.contains("stone")) return "stone";
            if (path.contains("wood") || path.contains("wooden")) return "wood";
            if (path.contains("leather")) return "leather";
            if (path.contains("chain")) return "chain";
            if (path.contains("copper")) return "copper";
        }

        // 尝试从工具 Tier 获取
        if (item instanceof net.minecraft.world.item.TieredItem tieredItem) {
            var tier = tieredItem.getTier();
            String tierName = tier.toString().toLowerCase();
            if (!tierName.isEmpty() && !tierName.contains("tier")) {
                return tierName;
            }
        }

        // 尝试从盔甲材质获取
        if (item instanceof net.minecraft.world.item.ArmorItem armorItem) {
            var material = armorItem.getMaterial();
            String materialName = material.toString().toLowerCase();
            if (!materialName.isEmpty()) {
                return materialName;
            }
        }

        return "unknown";
    }

    /**
     * 计算耐久度增量得分
     * <p>
     * 计算修复能恢复的耐久度占总耐久度的比例
     * </p>
     *
     * @param leftItem        左侧物品
     * @param rightItem       右侧物品
     * @param isRepair        是否为材料修复
     * @param isSameItemMerge 是否为相同物品合并
     * @param materialCost    材料消耗数量
     * @return 耐久度增量得分 (0.0 - 1.0)
     */
    private static double calculateDurabilityScore(ItemStack leftItem, ItemStack rightItem,
                                                   boolean isRepair, boolean isSameItemMerge, int materialCost) {
        if (!leftItem.isDamageableItem()) {
            return 0.0;
        }

        int maxDurability = leftItem.getMaxDamage();
        int currentDamage = leftItem.getDamageValue();
        int currentDurability = maxDurability - currentDamage;

        // 计算可恢复的耐久度
        int repairAmount = 0;

        if (isRepair) {
            // 材料修复：根据实际消耗的材料数量计算恢复量
            repairAmount = (int) (maxDurability * MATERIAL_REPAIR_RATIO * materialCost);
        } else if (isSameItemMerge) {
            // 相同物品合并：右侧物品剩余耐久度 + 12% 最大耐久度
            int rightDurability = rightItem.getMaxDamage() - rightItem.getDamageValue();
            repairAmount = rightDurability + (int) (maxDurability * MERGE_BONUS_RATIO);
        }

        // 计算恢复比例
        int newDurability = Math.min(maxDurability, currentDurability + repairAmount);
        int actualRepair = newDurability - currentDurability;

        return (double) actualRepair / maxDurability;
    }

    /**
     * 计算附魔强度得分（非线性）
     * <p>
     * 计算公式：pow(附魔总数量 + 最高附魔等级, exponent) / 40.0
     * 超过 1.0 则取 1.0
     * </p>
     *
     * @param leftItem           左侧物品
     * @param rightItem          右侧物品
     * @param outputItem         输出物品（用于合并附魔）
     * @param isEnchantmentMerge 是否为附魔书合并
     * @param isSameItemMerge    是否为相同物品合并
     * @return 附魔强度得分 (0.0 - 1.0)
     */
    private static double calculateEnchantmentScore(ItemStack leftItem, ItemStack rightItem, ItemStack outputItem,
                                                    boolean isEnchantmentMerge, boolean isSameItemMerge) {
        Map<Enchantment, Integer> leftEnchantments = EnchantmentHelper.getEnchantments(leftItem);
        Map<Enchantment, Integer> rightEnchantments = EnchantmentHelper.getEnchantments(rightItem);

        // 合并附魔
        Map<Enchantment, Integer> mergedEnchantments = new HashMap<>(leftEnchantments);

        if (isEnchantmentMerge || isSameItemMerge) {
            for (Map.Entry<Enchantment, Integer> entry : rightEnchantments.entrySet()) {
                Enchantment enchantment = entry.getKey();
                int rightLevel = entry.getValue();
                int leftLevel = mergedEnchantments.getOrDefault(enchantment, 0);

                // 合并规则：取较高等级，或等级+1（如果相同）
                int newLevel;
                if (leftLevel == rightLevel && leftLevel < enchantment.getMaxLevel()) {
                    newLevel = leftLevel + 1;
                } else {
                    newLevel = Math.max(leftLevel, rightLevel);
                }

                mergedEnchantments.put(enchantment, newLevel);
            }
        }

        if (mergedEnchantments.isEmpty()) {
            return 0.0;
        }

        // 计算附魔总数量
        int totalEnchantmentCount = mergedEnchantments.size();

        // 计算最高附魔等级
        int maxEnchantmentLevel = mergedEnchantments.values().stream()
                .max(Integer::compare)
                .orElse(0);

        // 使用非线性公式计算附魔强度得分
        double exponent = NotExpensiveConfig.getEnchantmentExponent();
        double rawScore = Math.pow(totalEnchantmentCount + maxEnchantmentLevel, exponent) / ENCHANTMENT_NORMALIZER;

        // 应用合并后的附魔到输出物品
        if (isEnchantmentMerge || isSameItemMerge) {
            applyEnchantments(outputItem, mergedEnchantments);
        }

        return Math.min(1.0, rawScore);
    }

    /**
     * 应用附魔到物品
     *
     * @param itemStack    物品
     * @param enchantments 附魔映射
     */
    private static void applyEnchantments(ItemStack itemStack, Map<Enchantment, Integer> enchantments) {
        // 先清除原有附魔
        EnchantmentHelper.setEnchantments(new HashMap<>(), itemStack);

        // 应用新附魔
        for (Map.Entry<Enchantment, Integer> entry : enchantments.entrySet()) {
            itemStack.enchant(entry.getKey(), entry.getValue());
        }
    }

    /**
     * 计算加权总分
     * <p>
     * 使用配置中的归一化权重系数进行加权计算
     * </p>
     *
     * @param materialScore    材质得分
     * @param durabilityScore  耐久度增量得分
     * @param enchantmentScore 附魔强度得分
     * @return 加权总分 (0.0 - 1.0)
     */
    private static double calculateWeightedScore(double materialScore, double durabilityScore, double enchantmentScore) {
        double materialRatio = NotExpensiveConfig.getNormalizedMaterialWeightRatio();
        double durabilityRatio = NotExpensiveConfig.getNormalizedDurabilityWeightRatio();
        double enchantmentRatio = NotExpensiveConfig.getNormalizedEnchantmentWeightRatio();

        return materialScore * materialRatio +
               durabilityScore * durabilityRatio +
               enchantmentScore * enchantmentRatio;
    }

    /**
     * 计算最终等级消耗
     * <p>
     * 公式：ceil(加权总分 * MAX_LEVEL)
     * 应用无附魔折扣
     * 应用多材料惩罚
     * 确保结果在 [1, MAX_LEVEL] 范围内
     * </p>
     *
     * @param weightedScore   加权总分
     * @param materialCost    材料消耗数量
     * @param hasEnchantments 是否有附魔
     * @return 最终等级消耗
     */
    private static int calculateFinalCost(double weightedScore, int materialCost, boolean hasEnchantments) {
        int maxLevel = NotExpensiveConfig.getMaxLevel();

        // 计算基础等级
        int baseCost = (int) Math.ceil(weightedScore * maxLevel);

        // 应用无附魔折扣
        if (!hasEnchantments) {
            double discount = NotExpensiveConfig.getUnenchantedDiscount();
            baseCost = (int) Math.ceil(baseCost * discount);
        }

        // 应用多材料惩罚
        if (materialCost > 1) {
            int additionalCost = (materialCost - 1) * NotExpensiveConfig.getPerMaterialAdditionalCost();
            baseCost += additionalCost;
        }

        // 确保结果在有效范围内 [1, maxLevel]
        return Math.max(1, Math.min(maxLevel, baseCost));
    }

    /**
     * 应用耐久度修复
     *
     * @param outputItem      输出物品
     * @param rightItem       右侧物品
     * @param isRepair        是否为材料修复
     * @param isSameItemMerge 是否为相同物品合并
     * @param materialCost    材料消耗数量
     */
    private static void applyDurabilityRepair(ItemStack outputItem, ItemStack rightItem,
                                              boolean isRepair, boolean isSameItemMerge, int materialCost) {
        if (!outputItem.isDamageableItem()) {
            return;
        }

        int maxDurability = outputItem.getMaxDamage();
        int currentDamage = outputItem.getDamageValue();
        int repairAmount = 0;

        if (isRepair) {
            // 材料修复：根据实际消耗的材料数量计算恢复量
            repairAmount = (int) (maxDurability * MATERIAL_REPAIR_RATIO * materialCost);
        } else if (isSameItemMerge) {
            // 相同物品合并
            int rightDurability = rightItem.getMaxDamage() - rightItem.getDamageValue();
            repairAmount = rightDurability + (int) (maxDurability * MERGE_BONUS_RATIO);
        }

        int newDamage = Math.max(0, currentDamage - repairAmount);
        outputItem.setDamageValue(newDamage);
    }

    /**
     * 抹除修复惩罚
     * <p>
     * 将 RepairCost 设置为 0，彻底废弃原版累计修复次数惩罚逻辑
     * </p>
     *
     * @param itemStack 物品
     */
    private static void clearRepairCost(ItemStack itemStack) {
        CompoundTag tag = itemStack.getOrCreateTag();
        tag.putInt("RepairCost", 0);
    }
}
