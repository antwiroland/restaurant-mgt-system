package com.restaurantmanager.core.order;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<OrderEntity, UUID> {
    Optional<OrderEntity> findByPickupCode(String pickupCode);

    /** Row lock for editing an order: concurrent edits, payments and status changes queue behind it. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select o from OrderEntity o where o.id = :id")
    Optional<OrderEntity> lockById(@org.springframework.data.repository.query.Param("id") UUID id);

    Optional<OrderEntity> findByTrackingCodeHash(String trackingCodeHash);

    boolean existsByTrackingCodeHash(String trackingCodeHash);

    List<OrderEntity> findByTableIdOrderByCreatedAtAsc(UUID tableId);

    List<OrderEntity> findByTable_QrTokenOrderByCreatedAtAsc(String tableToken);

    @Query("""
            select o from OrderEntity o
            where (:customerId is null or o.customerUserId = :customerId
                     or exists (select 1 from GroupSessionParticipantEntity p
                                where p.session = o.groupSession and p.userId = :customerId))
              and (:branchId is null or (o.branch is not null and o.branch.id = :branchId))
              and (:status is null or o.status = :status)
              and (:type is null or o.type = :type)
              and o.createdAt >= :from
              and o.createdAt < :to
            order by o.createdAt desc
            """)
    List<OrderEntity> findVisibleOrders(@Param("customerId") UUID customerId,
                                        @Param("branchId") UUID branchId,
                                        @Param("status") OrderStatus status,
                                        @Param("type") OrderType type,
                                        @Param("from") Instant from,
                                        @Param("to") Instant to);

    @Query(value = """
            select o from OrderEntity o
            left join fetch o.branch
            left join fetch o.table
            left join fetch o.groupSession
            where (:customerId is null or o.customerUserId = :customerId
                     or exists (select 1 from GroupSessionParticipantEntity p
                                where p.session = o.groupSession and p.userId = :customerId))
              and (:branchId is null or o.branch is null or o.branch.id = :branchId)
              and (:status is null or o.status = :status)
              and (:type is null or o.type = :type)
              and o.createdAt >= :from
              and o.createdAt < :to
            """,
           countQuery = """
            select count(o) from OrderEntity o
            where (:customerId is null or o.customerUserId = :customerId
                     or exists (select 1 from GroupSessionParticipantEntity p
                                where p.session = o.groupSession and p.userId = :customerId))
              and (:branchId is null or o.branch is null or o.branch.id = :branchId)
              and (:status is null or o.status = :status)
              and (:type is null or o.type = :type)
              and o.createdAt >= :from
              and o.createdAt < :to
            """)
    Page<OrderEntity> findVisibleOrdersPage(@Param("customerId") UUID customerId,
                                            @Param("branchId") UUID branchId,
                                            @Param("status") OrderStatus status,
                                            @Param("type") OrderType type,
                                            @Param("from") Instant from,
                                            @Param("to") Instant to,
                                            Pageable pageable);

    @Query("SELECT o FROM OrderEntity o LEFT JOIN FETCH o.table WHERE o.status NOT IN :excluded ORDER BY o.createdAt ASC")
    List<OrderEntity> findActiveForPublicDisplay(@Param("excluded") List<OrderStatus> excluded);

    @Query("""
            SELECT o FROM OrderEntity o
            LEFT JOIN FETCH o.table
            LEFT JOIN FETCH o.branch
            WHERE o.type IN :types
              AND o.status IN :statuses
              AND (:branchId IS NULL OR o.branch IS NULL OR o.branch.id = :branchId)
            ORDER BY o.createdAt ASC
            """)
    List<OrderEntity> findForKdsBoard(@Param("types") List<OrderType> types,
                                      @Param("statuses") List<OrderStatus> statuses,
                                      @Param("branchId") UUID branchId);

    List<OrderEntity> findByVoidedAtGreaterThanEqualAndVoidedAtLessThan(Instant from, Instant to);

    @Query("SELECT o FROM OrderEntity o WHERE lower(cast(o.id as String)) LIKE :prefix ORDER BY o.createdAt DESC")
    List<OrderEntity> findByIdPrefix(@Param("prefix") String prefix, org.springframework.data.domain.Pageable pageable);

    List<OrderEntity> findByTypeAndStatusAndCreatedAtBefore(OrderType type, OrderStatus status, Instant cutoff);

    /** Dine-in orders that may still be owed: not cancelled, not written off, placed since the cutoff. */
    @Query("""
            SELECT o FROM OrderEntity o
            JOIN FETCH o.table t
            LEFT JOIN FETCH t.branch
            WHERE o.type = com.restaurantmanager.core.order.OrderType.DINE_IN
              AND o.status <> com.restaurantmanager.core.order.OrderStatus.CANCELLED
              AND o.walkoutId IS NULL
              AND o.createdAt >= :since
            ORDER BY o.createdAt ASC
            """)
    List<OrderEntity> findOpenDineInSince(@Param("since") Instant since);

    List<OrderEntity> findByCreatedAtGreaterThanEqualAndCreatedAtLessThanAndStatusNot(Instant from, Instant to, OrderStatus status);

    long countByRiderUserIdAndStatusIn(UUID riderUserId, java.util.Collection<OrderStatus> statuses);

    List<OrderEntity> findByRiderUserIdAndStatusInOrderByCreatedAtAsc(UUID riderUserId, java.util.Collection<OrderStatus> statuses);

    Optional<OrderEntity> findFirstByGroupSession_IdOrderByCreatedAtDesc(UUID groupSessionId);

    /** Course dining: the orders (batches) of one meal, oldest first. */
    List<OrderEntity> findByDiningOrderIdOrderByCreatedAtAsc(UUID diningOrderId);

    List<OrderEntity> findByDiningOrderIdInOrderByCreatedAtAsc(java.util.Collection<UUID> diningOrderIds);

    List<OrderEntity> findByDiningOrderCourseIdOrderByCreatedAtAsc(UUID diningOrderCourseId);

    /**
     * Releases a held course to the kitchen: only orders still HELD change, so a release can never send the same dishes
     * twice. Returns how many orders were released. Clears the persistence context; reload what you need afterwards.
     */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update OrderEntity o
               set o.status = com.restaurantmanager.core.order.OrderStatus.PENDING,
                   o.releasedAt = :now, o.releasedBy = :releasedBy, o.updatedAt = :now
             where o.diningOrderCourseId = :courseId
               and o.status = com.restaurantmanager.core.order.OrderStatus.HELD
            """)
    int releaseHeldCourse(@Param("courseId") UUID courseId, @Param("releasedBy") UUID releasedBy, @Param("now") Instant now);
}
