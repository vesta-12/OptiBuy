package kz.optibuy.reference;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.reference.CategoryRef.AttributeDef;
import kz.optibuy.reference.CategoryRef.AttributeType;
import kz.optibuy.reference.CategoryRef.Option;
import kz.optibuy.reference.persistence.AttributeDefinition;
import kz.optibuy.reference.persistence.Category;
import kz.optibuy.reference.persistence.CategoryRepository;
import kz.optibuy.shared.measure.LocalizedText;

/** Read-only view of the categories for other modules. An archived category is shown too: products still point at it. */
@Service
public class CategoryDirectory {

    private final CategoryRepository categories;

    CategoryDirectory(CategoryRepository categories) {
        this.categories = categories;
    }

    @Transactional(readOnly = true)
    public Optional<CategoryRef> find(UUID id) {
        return categories.findById(id).map(CategoryDirectory::toRef);
    }

    /** The categories that exist, by id. An id without a category is not in the map. */
    @Transactional(readOnly = true)
    public Map<UUID, CategoryRef> findAll(Collection<UUID> ids) {
        Map<UUID, CategoryRef> found = new HashMap<>();
        if (!ids.isEmpty()) {
            categories.findAllById(ids).forEach(category -> found.put(category.getId(), toRef(category)));
        }
        return found;
    }

    /** Of these ids, the categories that exist and are not archived: the only kind that may be chosen anew (M-03). */
    @Transactional(readOnly = true)
    public Set<UUID> selectableIds(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Set.of();
        }
        return categories.findAllById(ids).stream().filter(category -> !category.isArchived())
                .map(Category::getId).collect(Collectors.toUnmodifiableSet());
    }

    /**
     * The categories that may be chosen (not archived), by the way a price list names them (M-04): the Russian and the
     * Kazakh name and the slug, lower case, {@code ё} as {@code е}, spaces collapsed. A label that two categories share
     * is left out, so a name never picks one of them by chance.
     */
    @Transactional(readOnly = true)
    public Map<String, UUID> selectableByLabel() {
        Map<String, UUID> byLabel = new HashMap<>();
        Set<String> ambiguous = new java.util.HashSet<>();
        for (Category category : categories.findAll()) {
            if (category.isArchived()) {
                continue;
            }
            List<String> labels = new java.util.ArrayList<>();
            labels.add(category.name().ru());
            if (category.name().kk() != null) {
                labels.add(category.name().kk());
            }
            labels.add(category.getSlug());
            for (String label : labels) {
                String key = label.toLowerCase(java.util.Locale.ROOT).replace('ё', 'е').strip().replaceAll("\\s+", " ");
                UUID previous = byLabel.putIfAbsent(key, category.getId());
                if (previous != null && !previous.equals(category.getId())) {
                    ambiguous.add(key);
                }
            }
        }
        ambiguous.forEach(byLabel::remove);
        return byLabel;
    }

    /** The categories that may be chosen (not archived) by their slug (D-36: the classifier of {@code sourcing} names a category by it). */
    @Transactional(readOnly = true)
    public Map<String, UUID> selectableIdsBySlug() {
        Map<String, UUID> bySlug = new HashMap<>();
        for (Category category : categories.findAll()) {
            if (!category.isArchived()) {
                bySlug.put(category.getSlug(), category.getId());
            }
        }
        return bySlug;
    }

    private static CategoryRef toRef(Category category) {
        List<AttributeDef> defs = category.getAttributeDefs().stream().map(CategoryDirectory::toDef).toList();
        return new CategoryRef(category.getId(), category.name(), defs);
    }

    private static AttributeDef toDef(AttributeDefinition data) {
        List<Option> options = data.options() == null ? List.of()
                : data.options().stream().map(CategoryDirectory::toOption).toList();
        LocalizedText name = data.name() == null ? LocalizedText.ofRussian(data.key()) : data.name();
        return new AttributeDef(data.key(), name, AttributeType.valueOf(data.type().name()), data.unit(),
                options, data.filterable(), data.matchRelevant());
    }

    private static Option toOption(AttributeDefinition.Option data) {
        return new Option(data.value(), data.label() == null ? LocalizedText.ofRussian(data.value()) : data.label());
    }
}
