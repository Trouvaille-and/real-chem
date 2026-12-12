package tech.chemistry;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.slf4j.Logger;

final class ChemistryData extends SimplePreparableReloadListener<ReactionRules> {
    private static final Logger LOGGER = LogUtils.getLogger();
    private volatile ReactionRules ruleSnapshot;

    void registerReload(AddReloadListenerEvent event) {
        event.addListener(this);
    }

    @Override
    protected ReactionRules prepare(ResourceManager manager, ProfilerFiller profiler) {
        try {
            return TransitionChemistry.load(TechChemistry.ELEMENT_TABLE, name -> read(manager, name));
        } catch (IOException | IllegalArgumentException | ArithmeticException e) {
            LOGGER.error("Chemistry data rejected; retaining previous catalog: {}", e.getMessage());
            throw new IllegalStateException("Chemistry data reload failed: " + e.getMessage(), e);
        }
    }

    @Override
    protected void apply(ReactionRules prepared, ResourceManager manager, ProfilerFiller profiler) {
        RadiationAppearance.reload(prepared.catalog);
        MetalWeathering.load(prepared.catalog);
        ruleSnapshot = prepared;
        LOGGER.info("Loaded chemistry catalog: {} substances, {} reactions", prepared.catalog.substanceCount(), prepared.catalog.reactionCount());
    }

    ReactionRules rules() { return ruleSnapshot; }

    private ChemistryCatalog catalog() {
        var data = ruleSnapshot;
        return data == null ? null : data.catalog;
    }

    void registerCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(MixtureCommands.commands(this));
        event.getDispatcher().register(Commands.literal("chemistry")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("data")
                        .executes(context -> {
                            var data = catalog();
                            if (data == null) return 0;
                            context.getSource().sendSuccess(() -> Component.literal(
                                    "Chemistry: %d substances, %d reactions".formatted(data.substanceCount(), data.reactionCount())), false);
                            return 1;
                        })
                        .then(Commands.argument("substance", StringArgumentType.word()).executes(context -> {
                            var data = catalog();
                            var id = StringArgumentType.getString(context, "substance");
                            var entry = data == null ? null : data.substance(id);
                            if (entry == null) {
                                context.getSource().sendFailure(Component.literal("Unknown chemistry substance: " + id));
                                return 0;
                            }
                            var analogue = TechChemistry.ELEMENT_TABLE.reactionTemplateSource(id);
                            var reactions = java.util.stream.Stream.concat(data.reactionsFor(id).stream(),
                                    data.reactionsFor(analogue).stream()).distinct().sorted(Comparator.naturalOrder()).toList();
                            context.getSource().sendSuccess(() -> Component.literal(
                                    "%s (%s), %s, #%06X, reactions: %s".formatted(entry.name(), entry.formula(), entry.phase(),
                                            entry.color(), String.join(", ", reactions))
                                    + (analogue.equals(id) ? "" : " | reaction template source: " + analogue)), false);
                            return 1;
                        }))));
    }

    java.util.List<MaterialBookMenu.Entry> bookEntries() {
        var data = catalog();
        if (data == null) return java.util.List.of();
        return data.substanceIds().stream().sorted().map(data::substance)
                .filter(ChemistryData::ordinaryBookMaterial).map(ChemistryData::bookEntry).toList();
    }

    java.util.List<MaterialBookMenu.Entry> bookIons() {
        var data = catalog();
        if (data == null) return java.util.List.of();
        return data.substanceIds().stream().sorted().map(data::substance).filter(substance -> substance.charge() != 0)
                .map(ChemistryData::bookEntry).toList();
    }

    static boolean ordinaryBookMaterial(ChemistryCatalog.Substance substance) {
        return substance != null && substance.charge() == 0 && !saltPrecipitate(substance);
    }

    private static boolean saltPrecipitate(ChemistryCatalog.Substance substance) {
        return substance != null && substance.phase().equals("solid")
                && java.util.Arrays.asList(substance.tags().split(";")).contains("salt_precipitate");
    }

    String bookPrecipitate(String anion, String cation, Map<String, Double> ions) {
        var data = catalog();
        if (data == null) return null;
        return data.reactionsFor(anion).stream().sorted()
                .map(data::reaction).filter(recipe -> recipe.scope().equals("phase_transfer") && recipe.phase().equals("solid"))
                .filter(recipe -> recipe.inputs().size() == 1 && recipe.outputs().size() == 2
                        && recipe.outputs().containsKey(anion) && recipe.outputs().containsKey(cation))
                .filter(recipe -> SaltMixtures.fractions(recipe.outputs(), id -> data.substance(id).charge()).equals(ions))
                .map(recipe -> recipe.inputs().keySet().iterator().next())
                .filter(id -> saltPrecipitate(data.substance(id)))
                .findFirst().orElse(null);
    }

    private static MaterialBookMenu.Entry bookEntry(ChemistryCatalog.Substance substance) {
        return new MaterialBookMenu.Entry(substance.id(), substance.name(), substance.formula(), substance.phase(),
                SubstanceCategory.mask(substance), substance.charge());
    }

    ChemistryCatalog.Substance substance(String id) {
        var snapshot = catalog();
        return snapshot == null ? null : snapshot.substance(id);
    }

    int color(String id) {
        return PaletteColors.serverColor(id, baseColor(id));
    }

    private int baseColor(String id) {
        var entry = substance(id);
        if (entry != null) return entry.color();
        var element = TechChemistry.ELEMENT_TABLE.get(id);
        if (element != null) return element.color();
        return id.equals("vanilla_lava") ? 0xE36B21 : PaletteColors.UNKNOWN;
    }

    int tint(MixtureBatch batch) {
        return MixtureColor.tint(batch, this::color);
    }

    int baseTint(MixtureBatch batch) {
        return MixtureColor.tint(batch, this::baseColor);
    }

    Map<String, Integer> defaultPalette() {
        Map<String, Integer> colors = new LinkedHashMap<>();
        colors.put("vanilla_lava", baseColor("vanilla_lava"));
        TechChemistry.ELEMENT_TABLE.elements().forEach(element -> colors.put(element.id(), baseColor(element.id())));
        var data = catalog();
        if (data != null) data.substanceIds().stream().sorted().filter(PaletteData::validId)
                .limit(PaletteData.MAX_COLORS - colors.size()).forEach(id -> colors.put(id, baseColor(id)));
        return Map.copyOf(colors);
    }

    String substanceTags(String id) {
        return TechChemistry.ELEMENT_TABLE.resolvedTags(id, source -> {
            var material = substance(source);
            return material == null ? "" : material.tags();
        });
    }

    private static String read(ResourceManager manager, String name) throws IOException {
        var path = ResourceLocation.fromNamespaceAndPath(TechChemistry.MOD_ID, "fixtures/" + name);
        String base;
        try (var input = manager.open(path)) {
            base = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        // One resource per addon and table. Higher-priority packs can replace a single contribution.
        var additions = manager.listResources("chemistry", id -> id.getPath().equals("chemistry/" + name));
        for (var id : additions.keySet().stream().sorted().toList()) {
            try (var input = additions.get(id).open()) {
                base = TransitionChemistry.join(base, new String(input.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException(id + ": " + ex.getMessage(), ex);
            }
        }
        return base;
    }
}
