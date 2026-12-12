package tech.chemistry;

import net.minecraft.world.item.ItemStack;

final class MixtureItems {
    static MixtureBatch batch(ItemStack stack) {
        if (stack.is(TechChemistry.WEATHERED_IRON_ITEM.get())) return MixtureBatch.pure(MixtureBatch.Form.BLOCK, 1296, "iron");
        if (stack.is(net.minecraft.world.item.Items.EXPOSED_COPPER) || stack.is(net.minecraft.world.item.Items.WEATHERED_COPPER)
                || stack.is(net.minecraft.world.item.Items.OXIDIZED_COPPER)) return MixtureBatch.pure(MixtureBatch.Form.BLOCK, 1296, "copper");
        var batch = stack.get(MixtureComponent.BATCH.get());
        return batch != null ? batch : ElementItems.vanillaBatch(stack.getItem());
    }

    static MixtureBatch total(ItemStack stack) {
        var batch = batch(stack);
        if (batch == null) throw new IllegalArgumentException("mixture.error.no_material");
        return batch.withVolume(batch.exactVolume().multiply(java.math.BigDecimal.valueOf(stack.getCount())));
    }

    static ItemStack powder(MixtureBatch total, int count) {
        return solid(total.withVolume(MixtureBatch.POWDER_VOLUME), count, TechChemistry.POWDER.get());
    }

    static ItemStack ingot(MixtureBatch total, int count) {
        var batch = total.asForm(MixtureBatch.Form.INGOT, MixtureBatch.POWDER_VOLUME);
        return solid(batch, count, TechChemistry.INGOT.get());
    }

    private static ItemStack solid(MixtureBatch batch, int count, net.minecraft.world.item.Item template) {
        if (batch.components().size() == 1) {
            var element = TechChemistry.ELEMENT_ITEMS.item(batch.components().keySet().iterator().next(), batch.form());
            if (element != null) return new ItemStack(element, count);
        }
        return withBatch(new ItemStack(template, count), batch);
    }

    static ItemStack cell(MixtureBatch batch) {
        return withBatch(new ItemStack(TechChemistry.FLUID_CELL.get()), batch);
    }

    static ItemStack preview(MixtureBatch batch) {
        if (batch == null) return ItemStack.EMPTY;
        return withBatch(new ItemStack(batch.form() == MixtureBatch.Form.POWDER
                ? TechChemistry.POWDER.get() : TechChemistry.FLUID_CELL.get()), batch);
    }

    static ItemStack withBatch(ItemStack stack, MixtureBatch batch) {
        MixtureCommands.write(stack, batch, TechChemistry.DATA);
        return stack;
    }

    static ItemStack sample(ChemistryCatalog.Substance material, MaterialBookMenu.Shape shape) {
        if (shape == MaterialBookMenu.Shape.TANK) {
            var form = material.phase().equals("gas") ? MixtureBatch.Form.GAS : LiquidPartition.liquidForm(material);
            if (material.charge() != 0) {
                double ion = .02 / (1.0 + Math.abs((double) material.charge()));
                String counter = material.charge() > 0 ? "chloride_ion" : "sodium_ion";
                return namedTank(material, new MixtureBatch(form, 1000, java.util.Map.of(
                        "water", .98, material.id(), ion, counter, .02 - ion)));
            }
            return namedTank(material, MixtureBatch.pure(form, 1000, material.id()));
        }
        var form = MixtureBatch.Form.valueOf(shape.name());
        if (form == MixtureBatch.Form.BLOCK) {
            var oxide = TechChemistry.OXIDATION_ITEMS.oxide(material.id(), 1);
            if (!oxide.isEmpty()) return oxide;
        }
        if (form == MixtureBatch.Form.BLOCK && material.id().equals("glass"))
            return new ItemStack(net.minecraft.world.item.Items.GLASS);
        var standard = TechChemistry.ELEMENT_ITEMS.item(material.id(), form);
        if (standard != null) return new ItemStack(standard);
        var item = switch (form) {
            case POWDER -> TechChemistry.POWDER.get();
            case INGOT -> TechChemistry.INGOT.get();
            case NUGGET -> TechChemistry.NUGGET.get();
            case BLOCK -> TechChemistry.MATERIAL_BLOCK_ITEM.get();
            default -> throw new IllegalArgumentException("Invalid solid form");
        };
        long amount = form == MixtureBatch.Form.NUGGET ? 16 : form == MixtureBatch.Form.BLOCK ? 1296 : 144;
        var sample = withBatch(new ItemStack(item), MixtureBatch.pure(form, amount, material.id()));
        sample.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.translatable("mixture.book.sample",
                        net.minecraft.network.chat.Component.translatableWithFallback(
                                "material.tech_chemistry." + material.id(), material.name()),
                        net.minecraft.network.chat.Component.translatable(
                                "mixture.form." + form.name().toLowerCase(java.util.Locale.ROOT))));
        return sample;
    }

    private static ItemStack namedTank(ChemistryCatalog.Substance material, MixtureBatch batch) {
        var stack = cell(batch);
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.translatable(
                "mixture.sample.tank", net.minecraft.network.chat.Component.translatableWithFallback(
                        "material.tech_chemistry." + material.id(), material.name()), batch.volume()));
        return stack;
    }

    static boolean insoluble(String id) {
        if (id.equals("silicon_dioxide") || id.equals("quartz")) return true;
        return java.util.Arrays.stream(TechChemistry.DATA.substanceTags(id).split(";"))
                .anyMatch(tag -> tag.equals("insoluble") || tag.equals("insoluble_impurity"));
    }
}
