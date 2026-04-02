package cn.soul2.not_expensive;

import cn.soul2.not_expensive.event.AnvilEventHandler;
import com.mojang.logging.LogUtils;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

/**
 * Not Expensive 模组主类
 * <p>
 * 重构铁砧修复机制，废弃原版 RepairCost 累计惩罚逻辑，
 * 使用线性加权算法计算经验消耗，移除 "Too Expensive" 限制。
 * </p>
 *
 * @author Soul2
 * @since 1.0.0
 */
@Mod(NotExpensive.MODID)
public class NotExpensive {

    /**
     * 模组 ID
     */
    public static final String MODID = "not_expensive";

    /**
     * 日志记录器
     */
    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * 模组构造函数
     * 初始化配置、注册事件监听器
     */
    public NotExpensive() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();

        // 注册通用设置事件
        modEventBus.addListener(this::commonSetup);

        // 注册配置文件
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, NotExpensiveConfig.SPEC);

        // 注册铁砧事件处理器到 Forge 事件总线
        MinecraftForge.EVENT_BUS.register(new AnvilEventHandler());

        LOGGER.info("Not Expensive mod initialized");
    }

    /**
     * 通用设置事件处理器
     *
     * @param event 通用设置事件
     */
    private void commonSetup(final FMLCommonSetupEvent event) {
        LOGGER.info("Not Expensive common setup complete");
        LOGGER.debug("Config - Max Level: {}", NotExpensiveConfig.getMaxLevel());
        LOGGER.debug("Config - Normalized Ratios: Material={}, Durability={}, Enchantment={}",
                NotExpensiveConfig.getNormalizedMaterialWeightRatio(),
                NotExpensiveConfig.getNormalizedDurabilityWeightRatio(),
                NotExpensiveConfig.getNormalizedEnchantmentWeightRatio());
    }
}
