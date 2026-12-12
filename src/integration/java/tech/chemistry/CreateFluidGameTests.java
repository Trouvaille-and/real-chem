package tech.chemistry;

import java.util.List;
import java.util.function.Consumer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.GameTestHolder;

@GameTestHolder(TechChemistry.MOD_ID)
public final class CreateFluidGameTests {
    @GameTestGenerator
    public static List<TestFunction> createFluidTests() {
        if (!ModList.get().isLoaded("create")) return List.of();
        return List.of(
                test("create_tank_ambient", 60, CreateFluidGameTests::ambientNeutralizes),
                test("create_tank_width_1", 60, helper -> mixesInTank(helper, 1)),
                test("create_tank_width_2", 60, helper -> mixesInTank(helper, 2)),
                test("create_tank_width_3", 60, helper -> mixesInTank(helper, 3)),
                test("create_pipe_and_pump", 800, CreateFluidGameTests::pumpsChangingComposition),
                test("create_spout_and_bucket", 140, CreateFluidGameTests::spoutFillsBucket),
                test("create_spout_and_cell", 140, CreateFluidGameTests::spoutFillsCell));
    }

    private static TestFunction test(String name, int timeout, Consumer<GameTestHelper> test) {
        return new TestFunction("create_fluids", name, "tech_chemistry:test_empty", timeout, 0, true, test);
    }

    private static Block block(String name) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("create", name));
    }

    private static IFluidHandler tank(GameTestHelper helper, BlockPos pos) {
        var found = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, helper.absolutePos(pos), null);
        require(helper, found != null, "Create block has no fluid handler at " + pos);
        return found;
    }

    private static FluidStack water(int amount) {
        return new FluidStack(Fluids.WATER, amount);
    }

    private static FluidStack methanol(int amount) {
        return MixtureFluids.encode(MixtureBatch.pure(MixtureBatch.Form.LIQUID, amount, "methanol"));
    }

    private static void ambientNeutralizes(GameTestHelper helper) {
        var pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, block("fluid_tank"));
        var tank = tank(helper, pos);
        var acid = MixtureFluids.encode(new MixtureBatch(MixtureBatch.Form.LIQUID, 1000,
                java.util.Map.of("water", .9, "nitric_acid", .1)));
        var base = MixtureFluids.encode(new MixtureBatch(MixtureBatch.Form.LIQUID, 1000,
                java.util.Map.of("water", .8, "hydroxide_ion", .1, "sodium_ion", .1)));
        require(helper, tank.fill(acid, FluidAction.EXECUTE) == 1000, "Create tank rejected acid");
        var original = tank.getFluidInTank(0).copy();
        require(helper, tank.fill(base, FluidAction.SIMULATE) == 1000, "Ambient reaction failed in preview");
        require(helper, FluidStack.matches(original, tank.getFluidInTank(0)), "Preview changed the tank");
        require(helper, tank.fill(base, FluidAction.EXECUTE) == 1000, "Create tank rejected base");
        var product = MixtureFluids.decode(tank.getFluidInTank(0)).components();
        require(helper, Math.abs(product.getOrDefault("water", 0.0) - .9) < 1e-12
                && Math.abs(product.getOrDefault("sodium_ion", 0.0) - .05) < 1e-12
                && Math.abs(product.getOrDefault("nitrate_ion", 0.0) - .05) < 1e-12
                && product.getOrDefault("hydrogen_ion", 0.0) < 1e-12
                && product.getOrDefault("hydroxide_ion", 0.0) < 1e-12,
                "Create tank failed to neutralize or retain spectators: " + product);
        helper.succeed();
    }

    private static void mixesInTank(GameTestHelper helper, int width) {
        var tank = block("fluid_tank");
        var origin = new BlockPos(1, 1, 1);
        helper.setBlock(origin, tank);
        int blockCapacity = tank(helper, origin).getTankCapacity(0);
        for (int x = 0; x < width; x++) for (int z = 0; z < width; z++)
            if (x != 0 || z != 0) helper.setBlock(origin.offset(x, 0, z), tank);
        helper.runAfterDelay(15, () -> {
            var controller = tank(helper, origin);
            var part = tank(helper, origin.offset(width - 1, 0, width - 1));
            require(helper, controller.getTankCapacity(0) == blockCapacity * width * width, "Incorrect Create tank size");
            require(helper, part == controller, "Tank part does not see the controller");
            require(helper, controller.fill(water(1000), FluidAction.EXECUTE) == 1000, "Water fill failed");
            var before = controller.getFluidInTank(0).copy();
            require(helper, part.fill(methanol(1000), FluidAction.SIMULATE) == 1000, "Mixed fill preview failed");
            require(helper, FluidStack.matches(before, controller.getFluidInTank(0)), "Preview changed tank content");
            require(helper, part.fill(methanol(1000), FluidAction.EXECUTE) == 1000, "Mixed fill execution failed");
            var contents = controller.getFluidInTank(0);
            require(helper, contents.getAmount() == 2000, "Mixing changed transfer volume");
            assertEthanol(helper, contents, 0.5);
            var incorrectRequest = methanol(200);
            require(helper, part.drain(incorrectRequest, FluidAction.EXECUTE).isEmpty(), "Wrong composition drained");
            var drained = part.drain(contents.copyWithAmount(1000), FluidAction.EXECUTE);
            require(helper, drained.getAmount() == 1000 && controller.getFluidInTank(0).getAmount() == 1000,
                    "Drain amount was not conserved");
            assertEthanol(helper, drained, 0.5);
            assertEthanol(helper, controller.getFluidInTank(0), 0.5);
            if (width == 1) assertTankColorUpdates(helper, part);
            helper.succeed();
        });
    }

    private static void assertTankColorUpdates(GameTestHelper helper, IFluidHandler tank) {
        int originalTint = MixtureFluids.tint(tank.getFluidInTank(0));
        var colorant = new MixtureBatch(MixtureBatch.Form.LIQUID, 1000, java.util.Map.of(
                "copper_ion", 0.5, "sulfate_ion", 0.5));
        require(helper, tank.fill(MixtureFluids.encode(colorant), FluidAction.EXECUTE) == 1000, "Colorant fill failed");
        var mixed = tank.getFluidInTank(0);
        int mixedTint = MixtureFluids.tint(mixed);
        var mixture = MixtureFluids.decode(mixed);
        require(helper, mixture != null && mixedTint != originalTint
                && mixedTint == (0xFF000000 | TechChemistry.DATA.tint(mixture)), "Tank retained an outdated liquid tint");
    }

    private static void pumpsChangingComposition(GameTestHelper helper) {
        var source = new BlockPos(0, 2, 2);
        var leftPipe = new BlockPos(1, 2, 2);
        var pump = new BlockPos(2, 2, 2);
        var rightPipe = new BlockPos(3, 2, 2);
        var receiver = new BlockPos(4, 2, 2);
        helper.setBlock(source, block("fluid_tank"));
        helper.setBlock(receiver, block("fluid_tank"));
        var pipe = block("fluid_pipe").defaultBlockState()
                .setValue(BlockStateProperties.EAST, true)
                .setValue(BlockStateProperties.WEST, true);
        helper.setBlock(leftPipe, pipe);
        helper.setBlock(rightPipe, pipe);
        helper.setBlock(pump, block("mechanical_pump").defaultBlockState()
                .setValue(BlockStateProperties.FACING, Direction.EAST));
        helper.setBlock(pump.north(), block("cogwheel").defaultBlockState()
                .setValue(BlockStateProperties.AXIS, Direction.Axis.X));
        helper.setBlock(pump.north().west(), block("creative_motor").defaultBlockState()
                .setValue(BlockStateProperties.FACING, Direction.EAST));
        helper.startSequence().thenExecute(() -> {
            require(helper, tank(helper, source).fill(methanol(3000), FluidAction.EXECUTE) == 3000, "Source refused methanol");
            require(helper, tank(helper, receiver).fill(water(1000), FluidAction.EXECUTE) == 1000, "Receiver refused water");
        }).thenWaitUntil(() -> require(helper, tank(helper, receiver).getFluidInTank(0).getAmount() >= 1200,
                "Powered Create network did not start flowing"))
                .thenExecute(() -> require(helper, tank(helper, source).fill(water(1000), FluidAction.EXECUTE) == 1000,
                        "Source refused its second mixture"))
                .thenWaitUntil(() -> {
                    var delivered = tank(helper, receiver).getFluidInTank(0);
                    int remaining = tank(helper, source).getFluidInTank(0).getAmount();
                    require(helper, delivered.getAmount() + remaining == 5000, "Pumped volume was not conserved");
                    require(helper, remaining == 0,
                            "Pump has not finished; source=" + remaining + " mB, receiver=" + delivered.getAmount() + " mB");
                    assertEthanol(helper, delivered, 0.6);
                }).thenSucceed();
    }

    private static void spoutFillsBucket(GameTestHelper helper) {
        spoutFillsContainer(helper, new ItemStack(Items.BUCKET));
    }

    private static void spoutFillsCell(GameTestHelper helper) {
        spoutFillsContainer(helper, new ItemStack(TechChemistry.FLUID_CELL.get()));
    }

    private static void spoutFillsContainer(GameTestHelper helper, ItemStack emptyContainer) {
        var depot = new BlockPos(2, 1, 2);
        var spout = depot.above(2);
        helper.setBlock(depot, block("depot"));
        helper.setBlock(spout, block("spout"));
        helper.runAfterDelay(3, () -> {
            var depotItems = helper.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, helper.absolutePos(depot), null);
            require(helper, depotItems != null, "Create depot has no item handler");
            var mixture = new MixtureBatch(MixtureBatch.Form.LIQUID, 1000, java.util.Map.of("methanol", 0.25, "water", 0.75));
            require(helper, tank(helper, spout).fill(MixtureFluids.encode(mixture), FluidAction.EXECUTE) == 1000,
                    "Create spout refused the mixture");
            require(helper, depotItems.insertItem(0, emptyContainer, false).isEmpty(), "Depot did not receive the container");
            helper.succeedWhen(() -> {
                var result = depotItems.getStackInSlot(0);
                var cap = result.getCapability(Capabilities.FluidHandler.ITEM);
                require(helper, cap != null && cap.getFluidInTank(0).getAmount() == 1000, "Spout did not fill the container");
                assertEthanol(helper, cap.getFluidInTank(0), 0.25);
                require(helper, tank(helper, spout).getFluidInTank(0).isEmpty(), "Spout did not debit fluid");
            });
        });
    }

    private static void assertEthanol(GameTestHelper helper, FluidStack fluid, double share) {
        var mixture = MixtureFluids.decode(fluid);
        require(helper, mixture != null && Math.abs(mixture.components().getOrDefault("methanol", 0.0) - share) < 1e-10,
                "Fluid composition changed in transfer");
    }

    private static void require(GameTestHelper helper, boolean valid, String message) {
        if (!valid) helper.fail(message);
    }
}
