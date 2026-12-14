package com.restaurantmanager.core.store;

import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.store.access.StoreAccessService;
import com.restaurantmanager.core.store.access.StoreAccessService.StoreAccess;
import com.restaurantmanager.core.store.access.StorePermission;
import com.restaurantmanager.core.store.catalog.CatalogService;
import com.restaurantmanager.core.store.catalog.CatalogService.CategoryRequest;
import com.restaurantmanager.core.store.catalog.CatalogService.CategoryView;
import com.restaurantmanager.core.store.catalog.CatalogService.UnitRequest;
import com.restaurantmanager.core.store.catalog.CatalogService.UnitView;
import com.restaurantmanager.core.store.common.StoreDirectoryService;
import com.restaurantmanager.core.store.common.StoreDirectoryService.DepartmentOption;
import com.restaurantmanager.core.store.common.StoreDirectoryService.StaffOption;
import com.restaurantmanager.core.store.common.StoreSettingsService;
import com.restaurantmanager.core.store.common.StoreSettingsService.SettingsRequest;
import com.restaurantmanager.core.store.common.StoreSettingsService.SettingsView;
import com.restaurantmanager.core.store.location.StoreLocationService;
import com.restaurantmanager.core.store.location.StoreLocationService.StoreRequest;
import com.restaurantmanager.core.store.location.StoreLocationService.StoreView;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Store configuration (settings, units, categories, store locations) and the pickers the other screens use. */
@RestController
@RequestMapping("/store")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','RIDER','CHEF')")
public class StoreSetupController {
    private static final StorePermission[] ANY_STORE_ROLE = {StorePermission.VIEW, StorePermission.REQUISITION_CREATE,
            StorePermission.REQUISITION_APPROVE, StorePermission.REQUISITION_ENDORSE, StorePermission.ISSUE,
            StorePermission.RETURN_PROCESS, StorePermission.REPORTS_VIEW, StorePermission.AUDIT_VIEW};

    private final StoreAccessService accessService;
    private final StoreSettingsService settings;
    private final CatalogService catalog;
    private final StoreLocationService locations;
    private final StoreDirectoryService directory;

    public StoreSetupController(StoreAccessService accessService, StoreSettingsService settings, CatalogService catalog,
                                StoreLocationService locations, StoreDirectoryService directory) {
        this.accessService = accessService;
        this.settings = settings;
        this.catalog = catalog;
        this.locations = locations;
        this.directory = directory;
    }

    private StoreAccess any(UserPrincipal principal) {
        return accessService.requireAny(principal, ANY_STORE_ROLE);
    }

    // ---- settings

    @GetMapping("/settings")
    public SettingsView settings(@AuthenticationPrincipal UserPrincipal principal) {
        any(principal);
        return settings.view();
    }

    @PutMapping("/settings")
    public SettingsView updateSettings(@Valid @RequestBody SettingsRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        StoreAccess access = accessService.require(principal, StorePermission.SETTINGS_MANAGE);
        return settings.update(request, access.userId());
    }

    // ---- units and categories

    @GetMapping("/units")
    public List<UnitView> units(@AuthenticationPrincipal UserPrincipal principal) {
        any(principal);
        return catalog.units();
    }

    @PostMapping("/units")
    public UnitView createUnit(@Valid @RequestBody UnitRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return catalog.saveUnit(null, request, accessService.require(principal, StorePermission.SETTINGS_MANAGE).userId());
    }

    @PutMapping("/units/{id}")
    public UnitView updateUnit(@PathVariable UUID id, @Valid @RequestBody UnitRequest request,
                               @AuthenticationPrincipal UserPrincipal principal) {
        return catalog.saveUnit(id, request, accessService.require(principal, StorePermission.SETTINGS_MANAGE).userId());
    }

    @GetMapping("/categories")
    public List<CategoryView> categories(@AuthenticationPrincipal UserPrincipal principal) {
        any(principal);
        return catalog.categories();
    }

    @PostMapping("/categories")
    public CategoryView createCategory(@Valid @RequestBody CategoryRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return catalog.saveCategory(null, request, accessService.require(principal, StorePermission.SETTINGS_MANAGE).userId());
    }

    @PutMapping("/categories/{id}")
    public CategoryView updateCategory(@PathVariable UUID id, @Valid @RequestBody CategoryRequest request,
                                       @AuthenticationPrincipal UserPrincipal principal) {
        return catalog.saveCategory(id, request, accessService.require(principal, StorePermission.SETTINGS_MANAGE).userId());
    }

    // ---- store locations

    @GetMapping("/stores")
    public List<StoreView> stores(@RequestParam(required = false) UUID branchId,
                                  @RequestParam(defaultValue = "false") boolean includeInactive,
                                  @AuthenticationPrincipal UserPrincipal principal) {
        return locations.list(any(principal), branchId, includeInactive);
    }

    @PostMapping("/stores")
    public StoreView createStore(@Valid @RequestBody StoreRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return locations.save(accessService.require(principal, StorePermission.SETTINGS_MANAGE), null, request);
    }

    @PutMapping("/stores/{id}")
    public StoreView updateStore(@PathVariable UUID id, @Valid @RequestBody StoreRequest request,
                                 @AuthenticationPrincipal UserPrincipal principal) {
        return locations.save(accessService.require(principal, StorePermission.SETTINGS_MANAGE), id, request);
    }

    // ---- directory

    @GetMapping("/directory/departments")
    public List<DepartmentOption> departments(@RequestParam(required = false) UUID branchId,
                                              @AuthenticationPrincipal UserPrincipal principal) {
        return directory.departments(any(principal), branchId);
    }

    @GetMapping("/directory/staff")
    public List<StaffOption> staff(@RequestParam(required = false) UUID branchId,
                                   @RequestParam(required = false) UUID departmentId,
                                   @RequestParam(required = false) String q,
                                   @AuthenticationPrincipal UserPrincipal principal) {
        return directory.staff(accessService.requireAny(principal, StorePermission.ISSUE, StorePermission.RETURN_PROCESS,
                StorePermission.WRITE_OFF_REQUEST, StorePermission.SETTINGS_MANAGE, StorePermission.REQUISITION_APPROVE,
                StorePermission.REPORTS_VIEW), branchId, departmentId, q);
    }
}
