package dev.isomorph.mc;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.chicken.Chicken;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.BlockState;

public final class IsomorphShowcaseScenes {
    private IsomorphShowcaseScenes() {}

    public static void buildSoulCathedral(MinecraftServer server, ServerLevel sl, int bx, int by, int bz) {
        final int flags = Block.UPDATE_CLIENTS;
        BlockState floorA = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
        BlockState floorB = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        BlockState crying = Blocks.CRYING_OBSIDIAN.defaultBlockState();
        BlockState seaLantern = Blocks.SEA_LANTERN.defaultBlockState();
        BlockState soulLantern = Blocks.SOUL_LANTERN.defaultBlockState();

        for (int z = -2; z <= 26; z++) {
            for (int x = -15; x <= 15; x++) {
                BlockState f = ((x + z) & 1) == 0 ? floorA : floorB;
                if (Math.abs(x) == 1 || Math.abs(x) == 11) {
                    f = (z % 4 == 0) ? seaLantern : crying;
                }
                sl.setBlock(new BlockPos(bx + x, by - 1, bz + z), f, flags);
            }
        }

        int[] pillarX = {-12, -6, 6, 12};
        int[] pillarZ = {6, 13, 20};
        for (int px : pillarX) {
            for (int pz : pillarZ) {
                for (int y = 0; y <= 8; y++) {
                    BlockState s = (y == 0 || y == 4 || y == 8) ? crying : floorB;
                    sl.setBlock(new BlockPos(bx + px, by + y, bz + pz), s, flags);
                }
                sl.setBlock(new BlockPos(bx + px, by + 9, bz + pz), soulLantern, flags);
            }
        }

        for (int pz : pillarZ) {
            for (int x = -12; x <= 12; x++) {
                sl.setBlock(new BlockPos(bx + x, by + 8, bz + pz),
                        (Math.abs(x) % 3 == 0) ? crying : floorB, flags);
                if (Math.abs(x) == 3 || Math.abs(x) == 9) {
                    sl.setBlock(new BlockPos(bx + x, by + 7, bz + pz), soulLantern, flags);
                }
            }
        }

        for (int x = -14; x <= 14; x++) {
            for (int y = 0; y <= 9; y++) {
                boolean accent = (y == 0 || y == 4 || y == 8 || Math.abs(x) == 4 || Math.abs(x) == 10);
                sl.setBlock(new BlockPos(bx + x, by + y, bz + 24), accent ? crying : floorB, flags);
            }
        }

        for (int z = -2; z <= 24; z++) {
            for (int y = 0; y <= 9; y++) {
                boolean accent = (y == 0 || y == 4 || y == 8 || (z % 6 == 0));
                BlockState w = (y == 5 && z % 6 == 3) ? seaLantern : (accent ? crying : floorB);
                sl.setBlock(new BlockPos(bx - 14, by + y, bz + z), w, flags);
                sl.setBlock(new BlockPos(bx + 14, by + y, bz + z), w, flags);
            }
            for (int x = -14; x <= 14; x++) {
                boolean rib = (z % 6 == 0) || (Math.abs(x) == 6);
                sl.setBlock(new BlockPos(bx + x, by + 10, bz + z), rib ? crying : floorA, flags);
            }
        }
        for (int x = -12; x <= 12; x += 4) {
            sl.setBlock(new BlockPos(bx + x, by + 5, bz + 23), seaLantern, flags);
        }

        BlockState chestSouth = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH);
        BlockState trappedSouth = Blocks.TRAPPED_CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH);
        BlockState enderChest = Blocks.ENDER_CHEST.defaultBlockState();
        for (int z = 7; z <= 18; z++) {
            for (int x = -11; x <= 11; x++) {
                if (Math.abs(x) <= 2) continue;
                if ((z == 13 || z == 6) && (Math.abs(x) == 6 || Math.abs(x) == 12)) continue;
                BlockState b0 = ((x + z) & 3) == 0 ? enderChest : (((x + z) & 1) == 0 ? chestSouth : trappedSouth);
                sl.setBlock(new BlockPos(bx + x, by, bz + z), b0, flags);
                if (z >= 10 && z <= 16 && (Math.abs(x) >= 4)) {
                    BlockState b1 = ((x + z) & 1) == 0 ? enderChest : chestSouth;
                    sl.setBlock(new BlockPos(bx + x, by + 1, bz + z), b1, flags);
                }
            }
        }

        BlockState oakSign = Blocks.OAK_SIGN.defaultBlockState();
        BlockState hangSign = Blocks.OAK_HANGING_SIGN.defaultBlockState();
        int sIdx = 0;
        for (int z = 5; z <= 19; z += 2) {
            placeGlowSign(sl, new BlockPos(bx - 2, by, bz + z), oakSign, DyeColor.CYAN,
                    "NODE L-" + (++sIdx), "LOCAL CACHE", "0-DIFF", flags);
            placeGlowSign(sl, new BlockPos(bx + 2, by, bz + z), oakSign, DyeColor.YELLOW,
                    "NODE R-" + sIdx, "VULKAN 26.4", "PRISM", flags);
        }
        for (int x = -11; x <= 11; x++) {
            if (Math.abs(x) <= 1) continue;
            placeGlowSign(sl, new BlockPos(bx + x, by + 2, bz + 12), oakSign,
                    (x & 1) == 0 ? DyeColor.CYAN : DyeColor.MAGENTA,
                    "VAULT " + (x + 12), "SOUL FLUX", "BATCH", flags);
            placeGlowSign(sl, new BlockPos(bx + x, by + 7, bz + 13), hangSign, DyeColor.CYAN,
                    "WING " + (x + 12), "SLAB OK", "ACTIVE", flags);
        }
        for (int x = -10; x <= 10; x++) {
            if (Math.abs(x) <= 1) continue;
            placeGlowSign(sl, new BlockPos(bx + x, by + 2, bz + 17), oakSign, DyeColor.WHITE,
                    "TIER " + (x + 11), "0-ULP", "SYNC", flags);
        }

        BlockState[] banners = {
                Blocks.BANNER.cyan().defaultBlockState(),
                Blocks.BANNER.magenta().defaultBlockState(),
                Blocks.BANNER.black().defaultBlockState(),
                Blocks.BANNER.blue().defaultBlockState()
        };
        for (int i = 0; i < 20; i++) {
            int x = -10 + i + (i >= 10 ? 1 : 0);
            sl.setBlock(new BlockPos(bx + x, by + 2, bz + 19), banners[i % banners.length], flags);
            sl.setBlock(new BlockPos(bx + x, by + 3, bz + 23), banners[(i + 1) % banners.length], flags);
        }

        BlockState[] shulkers = {
                Blocks.DYED_SHULKER_BOX.cyan().defaultBlockState(),
                Blocks.DYED_SHULKER_BOX.purple().defaultBlockState(),
                Blocks.DYED_SHULKER_BOX.magenta().defaultBlockState(),
                Blocks.DYED_SHULKER_BOX.blue().defaultBlockState()
        };
        for (int i = 0; i < 14; i++) {
            sl.setBlock(new BlockPos(bx - 7 + i, by, bz + 21), shulkers[i % shulkers.length], flags);
            sl.setBlock(new BlockPos(bx - 7 + i, by + 1, bz + 22), shulkers[(i + 2) % shulkers.length], flags);
        }

        for (int i = 0; i < 12; i++) {
            double ez = bz + 6.5 + i * 1.25;
            spawnArmoredStand(sl, bx - 3.2, by, ez, (i & 1) == 0);
            spawnArmoredStand(sl, bx + 3.2, by, ez, (i & 1) != 0);
        }
    }

    public static void spawnSoulCathedralParticles(Minecraft mc) {
        if (mc.level == null || mc.player == null) return;
        double px = mc.player.getX(), py = mc.player.getY() + 1.0, pz = mc.player.getZ();
        for (int i = 0; i < 2200; i++) {
            double ox = -11.5 + (i % 44) * 0.53;
            double oy = 0.2 + ((i / 44) % 10) * 0.55;
            double oz = 6.5 + (i / 440) * 3.1;
            mc.level.addParticle(ParticleTypes.SOUL_FIRE_FLAME, true, true, px + ox, py + oy, pz + oz, 0.0, 0.0, 0.0);
        }
        for (int i = 0; i < 1000; i++) {
            double ox = -9.5 + (i % 40) * 0.48;
            double oy = 1.4 + ((i / 40) % 5) * 0.95;
            double oz = 7.5 + (i / 200) * 2.8;
            mc.level.addParticle(ParticleTypes.END_ROD, true, true, px + ox, py + oy, pz + oz, 0.0, 0.0, 0.0);
        }
        for (int i = 0; i < 800; i++) {
            double ox = -8.0 + (i % 32) * 0.51;
            double oy = 0.8 + ((i / 32) % 5) * 0.72;
            double oz = 10.0 + (i / 160) * 2.2;
            mc.level.addParticle(ParticleTypes.FLAME, true, true, px + ox, py + oy, pz + oz, 0.0, 0.0, 0.0);
        }
    }

    public static void buildMobPlaza(MinecraftServer server, ServerLevel sl, int bx, int by, int bz) {
        final int flags = Block.UPDATE_CLIENTS;
        BlockState stoneBricks = Blocks.STONE_BRICKS.defaultBlockState();
        BlockState oakPlanks = Blocks.OAK_PLANKS.defaultBlockState();
        BlockState hay = Blocks.HAY_BLOCK.defaultBlockState();
        BlockState barrel = Blocks.BARREL.defaultBlockState();
        BlockState lantern = Blocks.LANTERN.defaultBlockState();
        BlockState chestSouth = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH);

        for (int z = -2; z <= 26; z++) {
            for (int x = -15; x <= 15; x++) {
                boolean border = (Math.abs(x) % 5 == 0 || z % 5 == 0);
                sl.setBlock(new BlockPos(bx + x, by - 1, bz + z), border ? stoneBricks : oakPlanks, flags);
            }
        }

        for (int z = 6; z <= 20; z++) {
            sl.setBlock(new BlockPos(bx - 12, by, bz + z), (z & 1) == 0 ? chestSouth : barrel, flags);
            sl.setBlock(new BlockPos(bx - 11, by, bz + z), chestSouth, flags);
            sl.setBlock(new BlockPos(bx + 11, by, bz + z), chestSouth, flags);
            sl.setBlock(new BlockPos(bx + 12, by, bz + z), (z & 1) == 0 ? barrel : chestSouth, flags);
            sl.setBlock(new BlockPos(bx - 12, by + 3, bz + z), oakPlanks, flags);
            sl.setBlock(new BlockPos(bx + 12, by + 3, bz + z), oakPlanks, flags);
            if (z % 4 == 0) {
                sl.setBlock(new BlockPos(bx - 12, by + 4, bz + z), lantern, flags);
                sl.setBlock(new BlockPos(bx + 12, by + 4, bz + z), lantern, flags);
            }
        }
        for (int x = -11; x <= 11; x++) {
            sl.setBlock(new BlockPos(bx + x, by, bz + 21), chestSouth, flags);
            sl.setBlock(new BlockPos(bx + x, by + 1, bz + 21), (x & 1) == 0 ? chestSouth : hay, flags);
            sl.setBlock(new BlockPos(bx + x, by + 4, bz + 22), oakPlanks, flags);
        }

        BlockState oakSign = Blocks.OAK_SIGN.defaultBlockState();
        for (int i = 0; i < 22; i++) {
            placeGlowSign(sl, new BlockPos(bx - 11 + i, by + 2, bz + 21), oakSign, DyeColor.BLACK,
                    "STALL #" + (i + 1), "EMERALDS", "OPEN", flags);
        }
        for (int z = 6; z <= 19; z++) {
            placeGlowSign(sl, new BlockPos(bx - 10, by, bz + z), oakSign, DyeColor.BLACK,
                    "WEST " + z, "TRADE", "OK", flags);
            placeGlowSign(sl, new BlockPos(bx + 10, by, bz + z), oakSign, DyeColor.BLACK,
                    "EAST " + z, "TRADE", "OK", flags);
        }
        BlockState[] banners = {
                Blocks.BANNER.red().defaultBlockState(),
                Blocks.BANNER.yellow().defaultBlockState(),
                Blocks.BANNER.blue().defaultBlockState(),
                Blocks.BANNER.cyan().defaultBlockState()
        };
        for (int i = 0; i < 24; i++) {
            sl.setBlock(new BlockPos(bx - 12 + i, by + 5, bz + 22), banners[i % banners.length], flags);
        }

        for (int r = 0; r < 10; r++) {
            for (int c = 0; c < 16; c++) {
                double ex = bx - 8.2 + c * 1.1;
                double ez = bz + 6.5 + r * 1.35;
                int id = r * 16 + c;
                spawnPlazaEntity(sl, id, ex, by, ez);
            }
        }
    }

    public static void spawnMobPlazaParticles(Minecraft mc) {
        if (mc.level == null || mc.player == null) return;
        double px = mc.player.getX(), py = mc.player.getY() + 1.4, pz = mc.player.getZ();
        for (int i = 0; i < 1400; i++) {
            double ox = -10.0 + (i % 35) * 0.58;
            double oy = 0.4 + ((i / 35) % 8) * 0.48;
            double oz = 6.5 + (i / 280) * 2.8;
            mc.level.addParticle(ParticleTypes.FLAME, true, true, px + ox, py + oy, pz + oz, 0.0, 0.0, 0.0);
        }
        for (int i = 0; i < 1000; i++) {
            double ox = -9.0 + (i % 32) * 0.58;
            double oy = 1.2 + ((i / 32) % 5) * 0.65;
            double oz = 7.0 + (i / 160) * 2.4;
            mc.level.addParticle(ParticleTypes.ENCHANT, true, true, px + ox, py + oy, pz + oz, 0.0, 0.0, 0.0);
        }
    }

    private static void spawnArmoredStand(ServerLevel sl, double x, double y, double z, boolean diamond) {
        ArmorStand stand = EntityTypes.ARMOR_STAND.create(sl, EntitySpawnReason.COMMAND);
        if (stand == null) return;
        stand.setPos(x, y, z);
        stand.setYRot(180.0f);
        stand.setNoGravity(true);
        stand.setItemSlot(EquipmentSlot.HEAD, new ItemStack(diamond ? Items.DIAMOND_HELMET : Items.NETHERITE_HELMET));
        stand.setItemSlot(EquipmentSlot.CHEST, new ItemStack(diamond ? Items.DIAMOND_CHESTPLATE : Items.NETHERITE_CHESTPLATE));
        stand.setItemSlot(EquipmentSlot.LEGS, new ItemStack(diamond ? Items.DIAMOND_LEGGINGS : Items.NETHERITE_LEGGINGS));
        stand.setItemSlot(EquipmentSlot.FEET, new ItemStack(diamond ? Items.DIAMOND_BOOTS : Items.NETHERITE_BOOTS));
        sl.addFreshEntity(stand);
    }

    private static void spawnPlazaEntity(ServerLevel sl, int id, double x, double y, double z) {
        int kind = id % 9;
        if (kind == 0) {
            spawnArmoredStand(sl, x, y, z, (id & 1) == 0);
            return;
        }
        Mob mob = switch (kind) {
            case 1, 2 -> EntityTypes.VILLAGER.create(sl, EntitySpawnReason.COMMAND);
            case 3 -> EntityTypes.IRON_GOLEM.create(sl, EntitySpawnReason.COMMAND);
            case 4 -> EntityTypes.COW.create(sl, EntitySpawnReason.COMMAND);
            case 5 -> EntityTypes.SHEEP.create(sl, EntitySpawnReason.COMMAND);
            case 6 -> EntityTypes.PIG.create(sl, EntitySpawnReason.COMMAND);
            case 7 -> EntityTypes.CHICKEN.create(sl, EntitySpawnReason.COMMAND);
            default -> (id & 1) == 0
                    ? EntityTypes.ZOMBIE.create(sl, EntitySpawnReason.COMMAND)
                    : EntityTypes.SKELETON.create(sl, EntitySpawnReason.COMMAND);
        };
        if (mob == null) return;
        mob.setPos(x, y, z);
        mob.setYRot(180.0f);
        mob.setYHeadRot(180.0f);
        mob.setNoAi(true);
        mob.setSilent(true);
        if (mob instanceof Zombie zmb) {
            zmb.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.GOLDEN_HELMET));
        } else if (mob instanceof Skeleton skel) {
            skel.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            skel.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        } else if (mob instanceof Villager || mob instanceof IronGolem) {
            if (id % 6 == 1) {
                mob.setCustomName(Component.literal("Trader #" + id));
                mob.setCustomNameVisible(true);
            }
        }
        sl.addFreshEntity(mob);
    }

    private static void placeGlowSign(
            ServerLevel sl, BlockPos pos, BlockState state, DyeColor color,
            String l0, String l1, String l2, int flags) {
        sl.setBlock(pos, state, flags);
        if (sl.getBlockEntity(pos) instanceof SignBlockEntity sign) {
            List<Component> lines = List.of(
                    Component.literal(l0),
                    Component.literal(l1),
                    Component.literal(l2),
                    Component.literal("Isomorph"));
            boolean glow = color != DyeColor.BLACK;
            SignText text = new SignText(lines, lines, color, glow);
            sign.setText(text, SignTextSlot.FRONT);
            sign.setText(text, SignTextSlot.BACK);
        }
    }
}
