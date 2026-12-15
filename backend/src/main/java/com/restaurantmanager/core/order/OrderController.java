package com.restaurantmanager.core.order;

import com.restaurantmanager.core.order.dto.GroupAddItemsRequest;
import com.restaurantmanager.core.order.dto.GroupCreateSessionRequest;
import com.restaurantmanager.core.order.dto.GroupFinalizeRequest;
import com.restaurantmanager.core.order.dto.GroupJoinRequest;
import com.restaurantmanager.core.order.dto.GroupJoinResponse;
import com.restaurantmanager.core.order.dto.GroupSessionResponse;
import com.restaurantmanager.core.order.dto.GroupUpdateItemRequest;
import com.restaurantmanager.core.order.dto.GroupViewResponse;
import com.restaurantmanager.core.order.dto.OrderCancelRequest;
import com.restaurantmanager.core.order.dto.OrderPublicStatusView;
import com.restaurantmanager.core.order.dto.OrderCreateRequest;
import com.restaurantmanager.core.order.dto.OrderResponse;
import com.restaurantmanager.core.order.dto.OrderStatusUpdateRequest;
import com.restaurantmanager.core.order.dto.PublicOrderTrackingResponse;
import com.restaurantmanager.core.order.dto.PublicTableOrderCreateRequest;
import com.restaurantmanager.core.order.dto.TableBillResponse;
import com.restaurantmanager.core.common.Pagination;
import com.restaurantmanager.core.security.UserPrincipal;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.restaurantmanager.core.table.access.TableGuestAccessService;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/orders")
public class OrderController {
    private final OrderService orderService;
    private final OrderTrackingService trackingService;
    private final TableGuestAccessService guestAccess;

    public OrderController(OrderService orderService, OrderTrackingService trackingService, TableGuestAccessService guestAccess) {
        this.orderService = orderService;
        this.trackingService = trackingService;
        this.guestAccess = guestAccess;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CUSTOMER')")
    public OrderResponse createOrder(@Valid @RequestBody OrderCreateRequest request,
                                     @AuthenticationPrincipal UserPrincipal principal,
                                     @org.springframework.web.bind.annotation.RequestHeader(value = OrderChannel.HEADER, required = false) String clientChannel,
                                     @org.springframework.web.bind.annotation.RequestHeader(value = TableGuestAccessService.HEADER, required = false) String tableAccess) {
        if (principal.role() == com.restaurantmanager.core.common.Role.CUSTOMER && request.type() == OrderType.DINE_IN) {
            guestAccess.requireForCustomerOrder(request.tableToken(), request.tableId(), tableAccess, principal.userId());
        }
        return orderService.createOrder(request, principal, clientChannel);
    }

    @PostMapping("/quote")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CUSTOMER')")
    public OrderService.OrderQuoteResponse quote(@Valid @RequestBody OrderCreateRequest request,
                                                 @AuthenticationPrincipal UserPrincipal principal,
                                                 @org.springframework.web.bind.annotation.RequestHeader(value = OrderChannel.HEADER, required = false) String clientChannel) {
        return orderService.quote(request, principal, OrderChannel.resolve(principal, clientChannel));
    }

    /** Public cart estimate (guests ordering from the web or a table QR). */
    @PostMapping("/public/quote")
    public OrderService.OrderQuoteResponse publicQuote(@Valid @RequestBody OrderCreateRequest request,
                                                       @org.springframework.web.bind.annotation.RequestHeader(value = OrderChannel.HEADER, required = false) String clientChannel) {
        // A guest on the website or app becomes a customer at checkout (SMS code), so quote for that channel.
        OrderChannel channel = "WEB".equalsIgnoreCase(clientChannel) ? OrderChannel.WEB
                : "MOBILE".equalsIgnoreCase(clientChannel) ? OrderChannel.MOBILE : OrderChannel.QR;
        return orderService.quote(request, null, channel);
    }

    @PutMapping("/{id}/tip")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CUSTOMER')")
    public OrderResponse updateTip(@PathVariable UUID id, @RequestBody TipRequest request,
                                   @AuthenticationPrincipal UserPrincipal principal) {
        return orderService.updateTip(id, request.amount(), request.percent(), principal);
    }

    public record TipRequest(java.math.BigDecimal amount, java.math.BigDecimal percent) {}

    /** Public: progress of a pickup/delivery order by tracking code; private details need {@code accessToken}. */
    @PostMapping("/public/track")
    public com.restaurantmanager.core.order.dto.PublicOrderTrackView track(
            @Valid @RequestBody com.restaurantmanager.core.order.dto.OrderTrackRequests.Track request) {
        return trackingService.track(request);
    }

    /** Public: text a verification code to the phone on the order. */
    @PostMapping("/public/track/verify/request")
    public com.restaurantmanager.core.order.dto.OrderTrackRequests.VerifyChallenge requestTrackVerification(
            @Valid @RequestBody com.restaurantmanager.core.order.dto.OrderTrackRequests.VerifyRequest request) {
        return trackingService.requestVerification(request.code());
    }

    /** Public: exchange the SMS code for a short-lived token that unlocks private details. */
    @PostMapping("/public/track/verify")
    public com.restaurantmanager.core.order.dto.OrderTrackRequests.AccessGrant verifyTrack(
            @Valid @RequestBody com.restaurantmanager.core.order.dto.OrderTrackRequests.Verify request) {
        return trackingService.verify(request.code(), request.otp());
    }

    @GetMapping("/public/status")
    public List<OrderPublicStatusView> listPublicOrders() {
        return orderService.listPublicOrders();
    }

    @PostMapping("/public/dine-in")
    @ResponseStatus(HttpStatus.CREATED)
    public OrderResponse createPublicDineInOrder(@Valid @RequestBody PublicTableOrderCreateRequest request,
                                                 @org.springframework.web.bind.annotation.RequestHeader(value = TableGuestAccessService.HEADER, required = false) String tableAccess) {
        // Only a guest who entered their phone number for this table may order to it, and under that number.
        TableGuestAccessService.Guest guest = guestAccess.require(request.tableToken(), tableAccess);
        guestAccess.requireSamePhone(guest, request.guestPhone());
        return orderService.createPublicDineInOrder(request);
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CUSTOMER')")
    public ResponseEntity<List<OrderResponse>> listOrders(@AuthenticationPrincipal UserPrincipal principal,
                                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                          @RequestParam(required = false) OrderStatus status,
                                                          @RequestParam(required = false) OrderType type,
                                                          @RequestParam(required = false) Integer page,
                                                          @RequestParam(required = false) Integer size) {
        Pagination.Params params = Pagination.from(page, size);
        Pagination.PagedResult<OrderResponse> result = orderService.listOrders(principal, from, to, status, type, params);
        return ResponseEntity.ok()
                .headers(Pagination.headers(result.total(), params))
                .body(result.data());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CUSTOMER')")
    public OrderResponse getOrder(@PathVariable UUID id,
                                  @AuthenticationPrincipal UserPrincipal principal) {
        return orderService.getOrder(id, principal);
    }

    /** Kitchen: mark one item ready / not ready (the order follows automatically). */
    @PatchMapping("/{id}/items/{itemId}/ready")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CHEF')")
    public OrderResponse setItemReady(@PathVariable UUID id,
                                      @PathVariable UUID itemId,
                                      @RequestBody ItemReadyRequest request,
                                      @AuthenticationPrincipal UserPrincipal principal) {
        return orderService.setItemReady(id, itemId, request == null || request.ready() == null || request.ready(), principal);
    }

    public record ItemReadyRequest(Boolean ready) {}

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CHEF')")
    public OrderResponse updateStatus(@PathVariable UUID id,
                                      @Valid @RequestBody OrderStatusUpdateRequest request,
                                      @AuthenticationPrincipal UserPrincipal principal) {
        return orderService.updateStatus(id, request, principal);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CUSTOMER')")
    public ResponseEntity<OrderResponse> cancelOrder(@PathVariable UUID id,
                                                     @AuthenticationPrincipal UserPrincipal principal,
                                                     @RequestBody(required = false) OrderCancelRequest request) {
        OrderService.CancelResult result = orderService.cancelOrder(id, principal, request);
        if (result.returnBody()) {
            return ResponseEntity.ok(result.order());
        }
        return ResponseEntity.noContent().build();
    }

    /**
     * Find an order by the number staff see (the first 8 characters of its id, e.g. 7D63D7F5) or by its full id.
     * Lets the payment screens take what is printed on the ticket instead of a pasted id.
     */
    @GetMapping("/lookup")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER')")
    public OrderResponse lookup(@RequestParam String number, @AuthenticationPrincipal UserPrincipal principal) {
        return orderService.lookupByNumber(number, principal);
    }

    @GetMapping("/pickup/{pickupCode}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER')")
    public OrderResponse findByPickupCode(@PathVariable String pickupCode, @AuthenticationPrincipal UserPrincipal principal) {
        return orderService.findByPickupCode(pickupCode, principal);
    }

    @PostMapping("/dine-in/tables/{tableId}/close")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER')")
    public void closeTable(@PathVariable UUID tableId,
                           @AuthenticationPrincipal UserPrincipal principal) {
        orderService.closeTable(tableId, principal);
    }

    @PostMapping("/dine-in/tables/{tableId}/reverse")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public void reverseTable(@PathVariable UUID tableId,
                             @AuthenticationPrincipal UserPrincipal principal) {
        orderService.reverseTable(tableId, principal);
    }

    @GetMapping("/dine-in/tables/{tableId}/bill")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER')")
    public TableBillResponse tableBill(@PathVariable UUID tableId,
                                       @AuthenticationPrincipal UserPrincipal principal) {
        return orderService.tableBillByTableId(tableId, principal);
    }

    @GetMapping("/public/dine-in/tables/{tableToken}/bill")
    public TableBillResponse publicTableBill(@PathVariable String tableToken) {
        return orderService.tableBillByTableToken(tableToken);
    }

    @GetMapping("/public/dine-in/tables/{tableToken}/tracking")
    public List<PublicOrderTrackingResponse> publicTableTracking(@PathVariable String tableToken) {
        return orderService.publicTableTracking(tableToken);
    }

    @PostMapping("/group/sessions")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CUSTOMER')")
    public GroupSessionResponse createGroupSession(@RequestBody(required = false) GroupCreateSessionRequest request,
                                                   @AuthenticationPrincipal UserPrincipal principal) {
        return orderService.createGroupSession(request, principal);
    }

    @PostMapping("/group/sessions/{code}/join")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CUSTOMER')")
    public GroupJoinResponse joinGroupSession(@PathVariable String code,
                                              @RequestBody(required = false) GroupJoinRequest request,
                                              @AuthenticationPrincipal UserPrincipal principal) {
        return orderService.joinGroupSession(code, request, principal);
    }

    @PostMapping("/group/sessions/{code}/items")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CUSTOMER')")
    public GroupViewResponse addGroupItems(@PathVariable String code,
                                           @Valid @RequestBody GroupAddItemsRequest request,
                                           @AuthenticationPrincipal UserPrincipal principal) {
        return orderService.addGroupItems(code, request, principal);
    }

    @GetMapping("/group/sessions/{code}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CUSTOMER')")
    public GroupViewResponse viewGroupSession(@PathVariable String code,
                                              @AuthenticationPrincipal UserPrincipal principal) {
        return orderService.viewGroupSession(code, principal);
    }

    @PatchMapping("/group/sessions/{code}/items/{itemId}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CUSTOMER')")
    public GroupViewResponse updateGroupItem(@PathVariable String code,
                                             @PathVariable UUID itemId,
                                             @Valid @RequestBody GroupUpdateItemRequest request,
                                             @AuthenticationPrincipal UserPrincipal principal) {
        return orderService.updateGroupItem(code, itemId, request, principal);
    }

    @DeleteMapping("/group/sessions/{code}/items/{itemId}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CUSTOMER')")
    public GroupViewResponse removeGroupItem(@PathVariable String code,
                                             @PathVariable UUID itemId,
                                             @AuthenticationPrincipal UserPrincipal principal) {
        return orderService.removeGroupItem(code, itemId, principal);
    }

    @PostMapping("/group/sessions/{code}/leave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CUSTOMER')")
    public void leaveGroupSession(@PathVariable String code,
                                  @AuthenticationPrincipal UserPrincipal principal) {
        orderService.leaveGroupSession(code, principal);
    }

    @PostMapping("/group/sessions/{code}/cancel")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CUSTOMER')")
    public GroupViewResponse cancelGroupSession(@PathVariable String code,
                                                @AuthenticationPrincipal UserPrincipal principal) {
        return orderService.cancelGroupSession(code, principal);
    }

    @PostMapping("/group/sessions/{code}/finalize")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CUSTOMER')")
    public OrderResponse finalizeGroupSession(@PathVariable String code,
                                              @Valid @RequestBody GroupFinalizeRequest request,
                                              @AuthenticationPrincipal UserPrincipal principal) {
        return orderService.finalizeGroupOrder(code, request, principal);
    }
}
