package kz.optibuy.reference.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.reference.persistence.Category;
import kz.optibuy.reference.persistence.CategoryRepository;
import kz.optibuy.reference.persistence.DeliveryZone;
import kz.optibuy.reference.persistence.DeliveryZoneRepository;

/** Reads the dictionaries. Any signed-in user may read them: they hold no data of an organization. */
@Service
public class ReferenceService {

    private final CategoryRepository categories;
    private final DeliveryZoneRepository zones;

    ReferenceService(CategoryRepository categories, DeliveryZoneRepository zones) {
        this.categories = categories;
        this.zones = zones;
    }

    /** Not archived, by {@code sort_order} and name. */
    @Transactional(readOnly = true)
    public List<Category> categories() {
        return categories.findByArchivedFalseOrderBySortOrderAscNameRuAsc();
    }

    /** Not archived, by {@code sort_order} and name. */
    @Transactional(readOnly = true)
    public List<DeliveryZone> deliveryZones() {
        return zones.findByArchivedFalseOrderBySortOrderAscNameRuAsc();
    }
}
