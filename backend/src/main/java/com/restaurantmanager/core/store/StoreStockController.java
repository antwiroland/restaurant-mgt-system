package com.restaurantmanager.core.store;

import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.store.access.StoreAccessService;
import com.restaurantmanager.core.store.access.StoreAccessService.StoreAccess;
import com.restaurantmanager.core.store.access.StorePermission;
import com.restaurantmanager.core.store.catalog.CatalogService;
import com.restaurantmanager.core.store.catalog.CatalogService.ItemRequest;
import com.restaurantmanager.core.store.catalog.IssueClassification;
import com.restaurantmanager.core.store.common.PageResult;
import com.restaurantmanager.core.store.ledger.MovementType;
import com.restaurantmanager.core.store.ledger.StockQueryService;
import com.restaurantmanager.core.store.ledger.StockQueryService.BalanceFilter;
import com.restaurantmanager.core.store.ledger.StockQueryService.BalanceView;
import com.restaurantmanager.core.store.ledger.StockQueryService.ItemDetail;
import com.restaurantmanager.core.store.ledger.StockQueryService.ItemFilter;
import com.restaurantmanager.core.store.ledger.StockQueryService.ItemOption;
import com.restaurantmanager.core.store.ledger.StockQueryService.ItemView;
import com.restaurantmanager.core.store.ledger.StockQueryService.MovementFilter;
import com.restaurantmanager.core.store.ledger.StockQueryService.MovementView;
import com.restaurantmanager.core.store.ledger.StockQueryService.StockStatus;
import com.restaurantmanager.core.store.ledger.StockService;
import com.restaurantmanager.core.store.ledger.StockService.AdjustmentRequest;
import com.restaurantmanager.core.store.ledger.StockService.MovementResult;
import com.restaurantmanager.core.store.ledger.StockService.OpeningRequest;
import com.restaurantmanager.core.store.ledger.StockService.QuarantineReleaseRequest;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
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

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/** Inventory items, stock balances, opening stock, adjustments, quarantine and the movement ledger. */
@RestController
@RequestMapping("/store")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','RIDER','CHEF','STORE')")
public class StoreStockController {
    private final StoreAccessService accessService;
    private final CatalogService catalog;
    private final StockQueryService queries;
    private final StockService stock;
    private final ZoneId zone;

    public StoreStockController(StoreAccessService accessService, CatalogService catalog, StockQueryService queries,
                                StockService stock, @org.springframework.beans.factory.annotation.Value("${app.timezone:Africa/Accra}") String zone) {
        this.accessService = accessService;
        this.catalog = catalog;
        this.queries = queries;
        this.stock = stock;
        this.zone = ZoneId.of(zone);
    }

    // ---- items

    @GetMapping("/items")
    public PageResult<ItemView> items(@RequestParam(required = false) String q,
                                      @RequestParam(required = false) UUID categoryId,
                                      @RequestParam(required = false) IssueClassification classification,
                                      @RequestParam(required = false) Boolean active,
                                      @RequestParam(required = false) StockStatus stock,
                                      @RequestParam(required = false) UUID branchId,
                                      @RequestParam(required = false) UUID storeId,
                                      @RequestParam(required = false) Integer page,
                                      @RequestParam(required = false) Integer size,
                                      @AuthenticationPrincipal UserPrincipal principal) {
        StoreAccess access = accessService.require(principal, StorePermission.VIEW);
        return queries.items(access, new ItemFilter(q, categoryId, classification, active, stock, branchId, storeId), page, size);
    }

    /** Slim list for pickers (requisition lines); open to anyone who may raise a requisition. */
    @GetMapping("/items/options")
    public List<ItemOption> itemOptions(@RequestParam(required = false) UUID storeId, @RequestParam(required = false) String q,
                                        @AuthenticationPrincipal UserPrincipal principal) {
        StoreAccess access = accessService.requireAny(principal, StorePermission.VIEW, StorePermission.REQUISITION_CREATE);
        return queries.options(access, storeId, q);
    }

    @GetMapping("/items/{id}")
    public ItemDetail item(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return queries.item(accessService.require(principal, StorePermission.VIEW), id);
    }

    @PostMapping("/items")
    public ItemDetail createItem(@Valid @RequestBody ItemRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        StoreAccess access = accessService.require(principal, StorePermission.ITEM_MANAGE);
        return queries.item(access, catalog.saveItem(null, request, access.userId()).getId());
    }

    @PutMapping("/items/{id}")
    public ItemDetail updateItem(@PathVariable UUID id, @Valid @RequestBody ItemRequest request,
                                 @AuthenticationPrincipal UserPrincipal principal) {
        StoreAccess access = accessService.require(principal, StorePermission.ITEM_MANAGE);
        return queries.item(access, catalog.saveItem(id, request, access.userId()).getId());
    }

    // ---- balances and stock postings

    @GetMapping("/balances")
    public PageResult<BalanceView> balances(@RequestParam(required = false) UUID branchId,
                                            @RequestParam(required = false) UUID storeId,
                                            @RequestParam(required = false) UUID categoryId,
                                            @RequestParam(required = false) String q,
                                            @RequestParam(required = false) StockStatus stock,
                                            @RequestParam(defaultValue = "false") boolean quarantineOnly,
                                            @RequestParam(required = false) Integer page,
                                            @RequestParam(required = false) Integer size,
                                            @AuthenticationPrincipal UserPrincipal principal) {
        StoreAccess access = accessService.require(principal, StorePermission.VIEW);
        return queries.balances(access, new BalanceFilter(branchId, storeId, categoryId, q, stock, quarantineOnly), page, size);
    }

    @PostMapping("/stock/opening")
    public MovementResult opening(@Valid @RequestBody OpeningRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return stock.opening(accessService.access(principal), request);
    }

    @PostMapping("/stock/adjustments")
    public MovementResult adjust(@Valid @RequestBody AdjustmentRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return stock.adjust(accessService.access(principal), request);
    }

    @PostMapping("/stock/quarantine/release")
    public MovementResult release(@Valid @RequestBody QuarantineReleaseRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return stock.releaseQuarantine(accessService.access(principal), request);
    }

    // ---- ledger

    @GetMapping("/movements")
    public PageResult<MovementView> movements(@RequestParam(required = false) UUID branchId,
                                              @RequestParam(required = false) UUID storeId,
                                              @RequestParam(required = false) UUID itemId,
                                              @RequestParam(required = false) MovementType type,
                                              @RequestParam(required = false) UUID departmentId,
                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                              @RequestParam(required = false) String reference,
                                              @RequestParam(required = false) Integer page,
                                              @RequestParam(required = false) Integer size,
                                              @AuthenticationPrincipal UserPrincipal principal) {
        StoreAccess access = accessService.requireAny(principal, StorePermission.VIEW, StorePermission.AUDIT_VIEW);
        return queries.movements(access, new MovementFilter(branchId, storeId, itemId, type, departmentId,
                from == null ? null : from.atStartOfDay(zone).toInstant(),
                to == null ? null : to.plusDays(1).atStartOfDay(zone).toInstant(), reference), page, size);
    }
}
