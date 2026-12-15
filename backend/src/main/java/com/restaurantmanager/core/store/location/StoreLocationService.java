package com.restaurantmanager.core.store.location;

import com.restaurantmanager.core.branch.BranchRepository;
import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.hr.org.DepartmentEntity;
import com.restaurantmanager.core.hr.org.DepartmentRepository;
import com.restaurantmanager.core.store.access.StoreAccessService.StoreAccess;
import com.restaurantmanager.core.store.common.StoreAuditService;
import com.restaurantmanager.core.store.common.StoreLookups;
import com.restaurantmanager.core.store.common.Texts;
import com.restaurantmanager.core.store.ledger.StoreBalanceEntity;
import com.restaurantmanager.core.store.ledger.StoreBalanceRepository;
import com.restaurantmanager.core.store.requisition.RequisitionRepository;
import com.restaurantmanager.core.store.requisition.RequisitionStatus;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Stores per branch: one central store, or a central store with departmental sub-stores. */
@Service
public class StoreLocationService {
    private static final Set<Role> STAFF = EnumSet.of(Role.ADMIN, Role.MANAGER, Role.CASHIER, Role.RIDER, Role.CHEF, Role.STORE);

    private final StoreRepository storeRepository;
    private final BranchRepository branchRepository;
    private final DepartmentRepository departmentRepository;
    private final UserRepository userRepository;
    private final StoreBalanceRepository balanceRepository;
    private final RequisitionRepository requisitionRepository;
    private final StoreLookups lookups;
    private final StoreAuditService audit;

    public StoreLocationService(StoreRepository storeRepository, BranchRepository branchRepository,
                                DepartmentRepository departmentRepository, UserRepository userRepository,
                                StoreBalanceRepository balanceRepository, RequisitionRepository requisitionRepository,
                                StoreLookups lookups, StoreAuditService audit) {
        this.storeRepository = storeRepository;
        this.branchRepository = branchRepository;
        this.departmentRepository = departmentRepository;
        this.userRepository = userRepository;
        this.balanceRepository = balanceRepository;
        this.requisitionRepository = requisitionRepository;
        this.lookups = lookups;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public StoreEntity store(UUID id) {
        return storeRepository.findById(id).orElseThrow(() -> new ApiException(404, "Store not found"));
    }

    /** A store the user may see (404 for a store outside their branches, so ids reveal nothing). */
    @Transactional(readOnly = true)
    public StoreEntity visibleStore(StoreAccess access, UUID id) {
        StoreEntity store = store(id);
        if (!access.canSeeStore(store)) {
            throw new ApiException(404, "Store not found");
        }
        return store;
    }

    /**
     * Stores in scope: one store when {@code storeId} is given, else the stores of {@code branchId}, else every store the
     * user may see. Inactive stores are included only on request.
     */
    @Transactional(readOnly = true)
    public List<StoreEntity> scope(StoreAccess access, UUID branchId, UUID storeId, boolean includeInactive) {
        if (storeId != null) {
            return List.of(visibleStore(access, storeId));
        }
        if (branchId != null) {
            access.assertBranch(branchId);
        }
        return storeRepository.findAllByOrderByNameAsc().stream()
                .filter(access::canSeeStore)
                .filter(s -> branchId == null || branchId.equals(s.getBranchId()))
                .filter(s -> includeInactive || s.isActive())
                .toList();
    }

    @Transactional(readOnly = true)
    public List<StoreView> list(StoreAccess access, UUID branchId, boolean includeInactive) {
        List<StoreEntity> stores = scope(access, branchId, null, includeInactive);
        return views(access, stores);
    }

    @Transactional(readOnly = true)
    public List<StoreView> views(StoreAccess access, List<StoreEntity> stores) {
        Map<UUID, String> branches = lookups.branchNames();
        Map<UUID, String> departments = lookups.departmentNames();
        Set<UUID> people = new HashSet<>();
        stores.forEach(s -> {
            people.add(s.getManagerUserId());
            people.add(s.getKeeperUserId());
        });
        Map<UUID, String> names = lookups.userNames(people);
        Map<UUID, String> storeNames = storeRepository.findAll().stream().collect(Collectors.toMap(StoreEntity::getId, StoreEntity::getName));
        Map<UUID, List<StoreBalanceEntity>> balances = balanceRepository.findByStoreIdIn(stores.stream().map(StoreEntity::getId).toList())
                .stream().collect(Collectors.groupingBy(StoreBalanceEntity::getStoreId));
        return stores.stream().map(s -> {
            List<StoreBalanceEntity> rows = balances.getOrDefault(s.getId(), List.of());
            long stocked = rows.stream().filter(b -> b.getAvailable().signum() > 0).count();
            List<DepartmentRef> served = s.getDepartmentIds().stream()
                    .map(d -> new DepartmentRef(d, departments.get(d)))
                    .sorted(Comparator.comparing(r -> Objects.toString(r.name(), "")))
                    .toList();
            return new StoreView(s.getId(), s.getCode(), s.getName(), s.getBranchId(), branches.get(s.getBranchId()),
                    s.getStoreType(), s.getParentStoreId(), storeNames.get(s.getParentStoreId()), s.getDescription(),
                    s.getManagerUserId(), names.get(s.getManagerUserId()), s.getKeeperUserId(), names.get(s.getKeeperUserId()),
                    s.getStorageLocation(), s.isActive(), served, stocked, access.canOperate(s), s.getVersion());
        }).toList();
    }

    @Transactional
    public StoreView save(StoreAccess access, UUID id, StoreRequest request) {
        StoreEntity store = id == null ? new StoreEntity() : visibleStore(access, id);
        if (id != null && request.version() != null && request.version() != store.getVersion()) {
            throw new ApiException(409, "Someone else changed this store. Reload it and try again");
        }
        String code = request.code().trim().toUpperCase();
        if (id == null ? storeRepository.existsByCodeIgnoreCase(code) : storeRepository.existsByCodeIgnoreCaseAndIdNot(code, id)) {
            throw new ApiException(409, "Another store already uses code " + code);
        }
        UUID branchId = request.branchId();
        if (branchId == null && lookups.anyBranches()) {
            throw new ApiException(400, "Choose the branch this store belongs to");
        }
        if (branchId != null) {
            if (!branchRepository.existsById(branchId)) {
                throw new ApiException(404, "Branch not found");
            }
            access.assertBranch(branchId);
        } else {
            access.assertBranch(null);
        }
        if (id != null && !Objects.equals(store.getBranchId(), branchId) && balanceRepository.findByStoreIdIn(List.of(id)).stream()
                .anyMatch(b -> b.getAvailable().signum() > 0 || b.getOnLoan().signum() > 0 || b.getQuarantine().signum() > 0)) {
            throw new ApiException(400, "This store holds stock, so it cannot move to another branch. Transfer the stock first");
        }

        UUID parentId = null;
        if (request.storeType() == StoreType.DEPARTMENTAL && request.parentStoreId() != null) {
            StoreEntity parent = store(request.parentStoreId());
            if (parent.getId().equals(id)) {
                throw new ApiException(400, "A store cannot be its own parent");
            }
            if (parent.getStoreType() != StoreType.CENTRAL || !Objects.equals(parent.getBranchId(), branchId)) {
                throw new ApiException(400, "A sub-store's parent must be a central store of the same branch");
            }
            parentId = parent.getId();
        }

        Set<UUID> departmentIds = new HashSet<>(request.departmentIds() == null ? List.of() : request.departmentIds());
        if (!departmentIds.isEmpty()) {
            List<DepartmentEntity> departments = departmentRepository.findAllById(departmentIds);
            if (departments.size() != departmentIds.size()) {
                throw new ApiException(404, "Department not found");
            }
            for (DepartmentEntity d : departments) {
                if (d.getBranchId() != null && !d.getBranchId().equals(branchId)) {
                    throw new ApiException(400, d.getName() + " belongs to another branch");
                }
            }
        }
        if (request.storeType() == StoreType.DEPARTMENTAL && departmentIds.isEmpty()) {
            throw new ApiException(400, "Name the departments this sub-store serves");
        }
        checkStaff(request.managerUserId(), branchId, "store manager");
        checkStaff(request.keeperUserId(), branchId, "storekeeper");

        boolean deactivating = id != null && store.isActive() && Boolean.FALSE.equals(request.active());
        if (deactivating) {
            boolean holdsStock = balanceRepository.findByStoreIdIn(List.of(id)).stream()
                    .anyMatch(b -> b.getAvailable().signum() > 0 || b.getOnLoan().signum() > 0 || b.getQuarantine().signum() > 0);
            if (holdsStock) {
                throw new ApiException(400, "This store still holds stock or has returnable items out. Clear them before closing it");
            }
            if (requisitionRepository.existsByStoreIdAndStatusIn(id, RequisitionStatus.OPEN)) {
                throw new ApiException(400, "This store has open requisitions. Finish or cancel them before closing it");
            }
        }

        store.setCode(code);
        store.setName(request.name().trim());
        store.setBranchId(branchId);
        store.setStoreType(request.storeType());
        store.setParentStoreId(parentId);
        store.setDescription(Texts.trimToNull(request.description()));
        store.setManagerUserId(request.managerUserId());
        store.setKeeperUserId(request.keeperUserId());
        store.setStorageLocation(Texts.trimToNull(request.storageLocation()));
        store.getDepartmentIds().clear();
        store.getDepartmentIds().addAll(departmentIds);
        if (request.active() != null) {
            store.setActive(request.active());
        }
        StoreEntity saved = storeRepository.saveAndFlush(store);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("code", code);
        meta.put("change", id == null ? "created" : deactivating ? "closed" : "updated");
        meta.put("type", request.storeType().name());
        audit.log(access.userId(), AuditAction.STORE_CONFIG_CHANGED, "Store", saved.getId(), meta);
        return views(access, List.of(saved)).get(0);
    }

    private void checkStaff(UUID userId, UUID branchId, String role) {
        if (userId == null) return;
        UserEntity user = userRepository.findById(userId).orElseThrow(() -> new ApiException(404, "User not found"));
        if (!user.isActive() || !STAFF.contains(user.getRole())) {
            throw new ApiException(400, "The " + role + " must be an active staff account");
        }
        UUID userBranch = user.getBranch() == null ? null : user.getBranch().getId();
        if (userBranch != null && branchId != null && !userBranch.equals(branchId)) {
            throw new ApiException(400, user.getName() + " works at another branch and cannot be this store's " + role);
        }
    }

    // ------------------------------------------------------------ DTOs

    public record StoreRequest(@NotBlank @Size(max = 20) String code,
                               @NotBlank @Size(max = 120) String name,
                               UUID branchId,
                               @NotNull StoreType storeType,
                               UUID parentStoreId,
                               @Size(max = 500) String description,
                               UUID managerUserId,
                               UUID keeperUserId,
                               @Size(max = 160) String storageLocation,
                               List<UUID> departmentIds,
                               Boolean active,
                               Long version) {}

    public record DepartmentRef(UUID id, String name) {}

    public record StoreView(UUID id, String code, String name, UUID branchId, String branchName, StoreType storeType,
                            UUID parentStoreId, String parentStoreName, String description, UUID managerUserId,
                            String managerName, UUID keeperUserId, String keeperName, String storageLocation,
                            boolean active, List<DepartmentRef> departments, long itemsInStock, boolean canOperate,
                            long version) {}
}
