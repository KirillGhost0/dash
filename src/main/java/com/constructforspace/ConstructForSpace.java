package com.constructforspace;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.Map;
import java.util.WeakHashMap;

@Mod(ConstructForSpace.ID)
public final class ConstructForSpace {
    public static final String ID = "constructforspace";
    public static final int MAX_COUNT = 2304;
    private static final String REGEN_KEY = ID + ":regeneration";
    private static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue GIVE, DUPLICATE, REGEN, PROTECT, OPS_ONLY;
    private static final ModConfigSpec.IntValue LIMIT;
    static {
        var b = new ModConfigSpec.Builder();
        GIVE = b.comment("Allow item catalog grants.").define("allowCatalog", true);
        DUPLICATE = b.comment("Allow copying inventory stacks with components.").define("allowDuplication", true);
        REGEN = b.comment("Allow persistent health restoration.").define("allowRegeneration", true);
        PROTECT = b.comment("Cancel incoming damage when regeneration is active.").define("protectFromDamage", true);
        OPS_ONLY = b.comment("False = all players may use features; true = permission level 2 required.").define("operatorsOnly", false);
        LIMIT = b.defineInRange("maxItemsPerRequest", MAX_COUNT, 1, MAX_COUNT);
        SPEC = b.build();
    }
    private final Map<ServerPlayer, Long> lastAction = new WeakHashMap<>();

    public ConstructForSpace(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, SPEC);
        modBus.addListener(this::registerPayloads);
        NeoForge.EVENT_BUS.addListener(this::tick);
        NeoForge.EVENT_BUS.addListener(this::damage);
        NeoForge.EVENT_BUS.addListener(this::clonePlayer);
    }
    public static boolean hasStick(Player player) {
        return player.getMainHandItem().is(Items.STICK) || player.getOffhandItem().is(Items.STICK);
    }
    private static boolean allowed(ServerPlayer player) {
        return !OPS_ONLY.get() || player.hasPermissions(2);
    }
    private static boolean active(ServerPlayer p) {
        return REGEN.get() && allowed(p) && p.getPersistentData().getBoolean(REGEN_KEY);
    }
    private void registerPayloads(RegisterPayloadHandlersEvent event) {
        var r = event.registrar("3.0.0");
        r.playToServer(Packets.Request.TYPE, Packets.Request.CODEC, this::request);
        r.playToClient(Packets.Reply.TYPE, Packets.Reply.CODEC, (msg, ctx) -> ctx.enqueueWork(() -> Packets.clientReply.accept(msg)));
    }
    private void request(Packets.Request req, IPayloadContext ctx) {
        ctx.enqueueWork(() -> { if (ctx.player() instanceof ServerPlayer p) process(p, req); });
    }
    private void reply(ServerPlayer p, String status, int inserted, String itemId) {
        PacketDistributor.sendToPlayer(p, new Packets.Reply(status, inserted, itemId, active(p)));
    }
    private void process(ServerPlayer p, Packets.Request req) {
        if (!p.isAlive() || p.isSpectator() || !hasStick(p) || !allowed(p)) {
            reply(p, "denied", 0, ""); return;
        }
        if (req.action() == Packets.STATUS) { reply(p, "ready", 0, ""); return; }
        long now = p.serverLevel().getGameTime();
        Long prev = lastAction.get(p);
        if (prev != null && now >= prev && now - prev < 3) { reply(p, "slow", 0, ""); return; }
        lastAction.put(p, now);
        if (req.action() == Packets.REGEN_ON || req.action() == Packets.REGEN_OFF) {
            if (req.action() == Packets.REGEN_ON && !REGEN.get()) { reply(p, "disabled", 0, ""); return; }
            p.getPersistentData().putBoolean(REGEN_KEY, req.action() == Packets.REGEN_ON);
            reply(p, "ready", 0, ""); return;
        }
        if (req.count() < 1 || req.count() > LIMIT.get()) { reply(p, "bad_count", 0, ""); return; }
        ItemStack template;
        if (req.action() == Packets.GIVE) {
            if (!GIVE.get()) { reply(p, "disabled", 0, ""); return; }
            var id = ResourceLocation.tryParse(req.itemId());
            if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) { reply(p, "invalid", 0, ""); return; }
            var item = BuiltInRegistries.ITEM.get(id);
            template = item.getDefaultInstance();
        } else if (req.action() == Packets.DUPLICATE) {
            if (!DUPLICATE.get()) { reply(p, "disabled", 0, ""); return; }
            if (req.slot() < 0 || req.slot() >= 36) { reply(p, "invalid", 0, ""); return; }
            template = p.getInventory().getItem(req.slot()).copy();
            if (!BuiltInRegistries.ITEM.getKey(template.getItem()).toString().equals(req.itemId())) {
                reply(p, "changed", 0, ""); return;
            }
        } else { reply(p, "invalid", 0, ""); return; }
        if (template.isEmpty() || !template.getItem().isEnabled(p.level().enabledFeatures())) {
            reply(p, "invalid", 0, ""); return;
        }
        int inserted = insert(p, template, req.count());
        p.getInventory().setChanged();
        p.containerMenu.broadcastChanges();
        reply(p, inserted == req.count() ? "success" : "full", inserted,
            req.action() == Packets.GIVE ? req.itemId() : "");
    }
    // Explicitly restrict to 36 main inventory slots; never drop items or overwrite existing stacks.
    private int insert(ServerPlayer p, ItemStack template, int count) {
        var inventory = p.getInventory();
        int remaining = count;
        int max = Math.max(1, Math.min(64, template.getMaxStackSize()));
        for (int i = 0; i < 36 && remaining > 0; i++) {
            var stack = inventory.getItem(i);
            if (stack.isEmpty() || !ItemStack.isSameItemSameComponents(stack, template)) continue;
            int n = Math.min(remaining, Math.max(0, Math.min(max, stack.getMaxStackSize()) - stack.getCount()));
            if (n > 0) { stack.grow(n); remaining -= n; }
        }
        for (int i = 0; i < 36 && remaining > 0; i++) {
            if (!inventory.getItem(i).isEmpty()) continue;
            int n = Math.min(remaining, max);
            inventory.setItem(i, template.copyWithCount(n)); remaining -= n;
        }
        return count - remaining;
    }
    private void tick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer p && p.isAlive() && !p.isSpectator() && active(p)
            && p.getHealth() < p.getMaxHealth()) p.setHealth(p.getMaxHealth());
    }
    private void damage(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && !p.isSpectator() && active(p) && PROTECT.get())
            event.setCanceled(true);
    }
    private void clonePlayer(PlayerEvent.Clone event) {
        if (event.getOriginal().getPersistentData().getBoolean(REGEN_KEY))
            event.getEntity().getPersistentData().putBoolean(REGEN_KEY, true);
    }
}
