import { apiRequest, downloadFile, type DownloadedFile, type StaffSession } from "@/lib/apiClient";

// ---------------------------------------------------------------------------
// Types (mirror backend records in com.restaurantmanager.core.store)
// ---------------------------------------------------------------------------

export type Page<T> = { items: T[]; page: number; size: number; total: number };
export type Classification = "RETURNABLE" | "NON_RETURNABLE";
export type StockStatus = "OK" | "LOW" | "OUT";
export type StockState = "AVAILABLE" | "QUARANTINE" | "ON_LOAN";
export type StoreType = "CENTRAL" | "DEPARTMENTAL";
export type MovementType =
  | "STOCK_OPENING" | "STOCK_RECEIVED" | "STOCK_ISSUED" | "STOCK_RETURNED" | "STOCK_TRANSFER_OUT" | "STOCK_TRANSFER_IN"
  | "STOCK_ADJUSTMENT" | "WASTAGE" | "WRITE_OFF" | "POS_CONSUMPTION" | "PRODUCTION_CONSUMPTION" | "QUARANTINE_RELEASE" | "ISSUE_REVERSAL";
export type RequisitionStatus =
  | "DRAFT" | "SUBMITTED" | "PENDING_APPROVAL" | "APPROVED" | "PARTIALLY_ISSUED" | "ISSUED" | "REJECTED" | "CANCELLED";
export type WaybillStatus = "PENDING_ACKNOWLEDGEMENT" | "ACKNOWLEDGED" | "REVERSED";
export type ObligationStatus = "OUTSTANDING" | "PARTIALLY_RETURNED" | "FULLY_RETURNED" | "CLOSED_WITH_WRITE_OFF" | "CANCELLED";
export type ItemCondition = "GOOD" | "DAMAGED" | "INCOMPLETE" | "UNUSABLE";
export type WriteOffKind = "MISSING" | "LOST" | "DAMAGED" | "UNUSABLE" | "EXPIRED";
export type WriteOffSource = "OBLIGATION" | "QUARANTINE";
export type WriteOffStatus = "PENDING_APPROVAL" | "APPROVED" | "REJECTED";

export const REQUISITION_STATUSES: RequisitionStatus[] = [
  "DRAFT", "SUBMITTED", "PENDING_APPROVAL", "APPROVED", "PARTIALLY_ISSUED", "ISSUED", "REJECTED", "CANCELLED",
];
export const MOVEMENT_TYPES: MovementType[] = [
  "STOCK_OPENING", "STOCK_ISSUED", "STOCK_RETURNED", "STOCK_ADJUSTMENT", "WASTAGE", "WRITE_OFF", "QUARANTINE_RELEASE", "ISSUE_REVERSAL",
];
export const CONDITIONS: ItemCondition[] = ["GOOD", "DAMAGED", "INCOMPLETE", "UNUSABLE"];
export const WRITE_OFF_KINDS: WriteOffKind[] = ["MISSING", "LOST", "DAMAGED", "UNUSABLE", "EXPIRED"];

export type StoreAccess = {
  userId: string; name: string; role: string; permissions: string[]; allBranches: boolean; branchIds: string[];
  departmentId: string | null; departmentName: string | null; staffNumber: string | null; assignedStoreIds: string[];
};

export type Unit = { id: string; code: string; name: string; allowsDecimal: boolean; active: boolean };
export type UnitInput = { code: string; name: string; allowsDecimal: boolean; active?: boolean };
export type Category = { id: string; code: string; name: string; parentId: string | null; parentName: string | null; description: string | null; active: boolean };
export type CategoryInput = { code: string; name: string; parentId?: string | null; description?: string; active?: boolean };
export type Conversion = { unitId: string; code: string; name: string; factor: number };

export type Item = {
  id: string; sku: string; barcode: string | null; name: string; description: string | null;
  categoryId: string; categoryName: string; subcategoryId: string | null; subcategoryName: string | null;
  baseUnit: Unit; purchaseUnit: Unit | null; conversions: Conversion[];
  costPrice: number | null; minLevel: number | null; maxLevel: number | null; reorderLevel: number | null;
  preferredSupplier: string | null; storageLocation: string | null; batchTracked: boolean; expiryTracked: boolean;
  classification: Classification; defaultReturnDays: number | null; ingredientId: string | null;
  ingredientName: string | null; ingredientUnit: string | null; ingredientFactor: number; active: boolean;
  available: number; quarantine: number; onLoan: number; value: number | null; stockStatus: StockStatus;
  storesHolding: number; version: number; updatedAt: string;
};
export type ItemInput = {
  sku: string; barcode?: string | null; name: string; description?: string | null; categoryId: string; subcategoryId?: string | null;
  baseUnitId: string; purchaseUnitId?: string | null; units: { unitId: string; factor: number }[];
  costPrice?: number | null; minLevel?: number | null; maxLevel?: number | null; reorderLevel?: number | null;
  preferredSupplier?: string | null; storageLocation?: string | null; batchTracked?: boolean; expiryTracked?: boolean;
  classification: Classification; defaultReturnDays?: number | null; active?: boolean; version?: number;
  ingredientId?: string | null; ingredientFactor?: number | null;
};
export type Balance = {
  storeId: string; storeName: string; branchId: string | null; branchName: string | null; itemId: string; sku: string; itemName: string;
  categoryId: string; categoryName: string; unitCode: string; classification: Classification; available: number; quarantine: number;
  onLoan: number; unitCost: number | null; value: number | null; reorderLevel: number | null; status: StockStatus; updatedAt: string;
};
export type ItemDetail = { item: Item; balances: Balance[] };
export type ItemOption = {
  id: string; sku: string; name: string; categoryName: string; unitCode: string; decimalUnit: boolean;
  classification: Classification; defaultReturnDays: number | null; available: number | null;
};
export type Movement = {
  id: string; createdAt: string; storeId: string; storeName: string; branchId: string | null; branchName: string | null;
  itemId: string; sku: string; itemName: string; unitCode: string; type: MovementType; state: StockState; quantity: number;
  unitCost: number | null; previousBalance: number; resultingBalance: number; referenceType: string | null; referenceId: string | null;
  referenceNo: string | null; departmentId: string | null; departmentName: string | null; reason: string | null; actorId: string | null; actorName: string | null;
};
export type MovementResult = { movementId: string; reference: string; type: MovementType; quantity: number };

export type DepartmentRef = { id: string; name: string };
export type Store = {
  id: string; code: string; name: string; branchId: string | null; branchName: string | null; storeType: StoreType;
  parentStoreId: string | null; parentStoreName: string | null; description: string | null; managerUserId: string | null;
  managerName: string | null; keeperUserId: string | null; keeperName: string | null; storageLocation: string | null;
  departments: DepartmentRef[]; active: boolean; itemsInStock: number; canOperate: boolean; version: number;
};
export type StoreInput = {
  code: string; name: string; branchId?: string | null; storeType: StoreType; parentStoreId?: string | null; description?: string | null;
  managerUserId?: string | null; keeperUserId?: string | null; storageLocation?: string | null; departmentIds: string[]; active?: boolean; version?: number;
};
export type Settings = { requireDepartmentEndorsement: boolean; allowSelfApproval: boolean; defaultReturnDays: number; expiryWarningDays: number; updatedAt: string | null };
export type DepartmentOption = { id: string; code: string; name: string; branchId: string | null; branchName: string | null };
export type StaffOption = {
  id: string; name: string; role: string; branchId: string | null; staffNumber: string | null; departmentId: string | null;
  departmentName: string | null; hasPin: boolean;
};

export type RequisitionSummary = {
  id: string; number: string; status: RequisitionStatus; storeId: string; storeName: string; branchId: string | null; branchName: string | null;
  departmentId: string; departmentName: string | null; requestedById: string; requestedByName: string | null; purpose: string | null;
  requiredDate: string | null; lineCount: number; hasReturnables: boolean; createdAt: string; submittedAt: string | null;
};
export type RequisitionLine = {
  id: string; lineNo: number; itemId: string; sku: string; itemName: string; categoryName: string; unitCode: string; decimalUnit: boolean;
  requestedQty: number; approvedQty: number | null; issuedQty: number; cancelledQty: number; remainingQty: number;
  classification: Classification; classificationOverridden: boolean; overrideReason: string | null; expectedReturnDate: string | null;
  notes: string | null; availableInStore: number | null; itemReturnDays: number | null;
};
export type HistoryStep = { action: string; actorId: string | null; actorName: string | null; comment: string | null; at: string };
export type RequisitionActions = {
  edit: boolean; submit: boolean; endorse: boolean; approve: boolean; reject: boolean; cancel: boolean; issue: boolean; closeRemaining: boolean;
};
export type RequisitionDetail = {
  summary: RequisitionSummary; destination: string | null; notes: string | null;
  endorsedByName: string | null; endorsedAt: string | null; approvedByName: string | null; approvedAt: string | null;
  rejectedByName: string | null; rejectedAt: string | null; rejectionReason: string | null;
  cancelledByName: string | null; cancelledAt: string | null; cancelReason: string | null;
  lines: RequisitionLine[]; history: HistoryStep[]; actions: RequisitionActions; defaultReturnDays: number; version: number;
};
export type RequisitionLineInput = {
  itemId: string; quantity: number; classification?: Classification | null; overrideReason?: string | null;
  expectedReturnDate?: string | null; notes?: string | null;
};
export type RequisitionInput = {
  storeId: string; departmentId?: string | null; destination?: string | null; requiredDate?: string | null; purpose?: string | null;
  notes?: string | null; lines: RequisitionLineInput[]; submit: boolean; version?: number;
};
export type IssueInput = {
  requestKey: string; recipientUserId?: string | null; shortfallReason?: string | null; notes?: string | null; version?: number;
  lines: { lineId: string; quantity: number; expectedReturnDate?: string | null; cancelRest?: boolean }[];
};

export type WaybillSummary = {
  id: string; number: string; status: WaybillStatus; requisitionId: string; requisitionNo: string | null; storeId: string; storeName: string;
  departmentId: string; departmentName: string | null; issuedByName: string | null; issuedAt: string; recipientId: string; recipientName: string;
  acknowledgedAt: string | null; lineCount: number; returnableLines: number; outstandingQty: number; printCount: number;
};
export type WaybillLine = {
  lineNo: number; itemId: string; itemCode: string; itemName: string; categoryName: string | null; unitCode: string;
  classification: Classification; qtyRequested: number; qtyApproved: number; qtyIssued: number; expectedReturnDate: string | null;
  qtyReturned: number | null; qtyWrittenOff: number | null; qtyOutstanding: number | null; obligationId: string | null;
  obligationStatus: ObligationStatus | null; unitCost: number | null;
};
export type WaybillDocument = {
  id: string; number: string; status: WaybillStatus; product: string; venueName: string; requisitionId: string; requisitionNo: string;
  purpose: string | null; branchId: string | null; branchName: string | null; storeId: string; storeCode: string; storeName: string;
  departmentId: string; departmentName: string | null; issuedById: string; issuedByName: string; issuedByStaffNo: string | null; issuedAt: string;
  recipientId: string; recipientName: string; recipientStaffNo: string | null; acknowledgedAt: string | null;
  acknowledgementMethod: "OWN_SESSION" | "RECIPIENT_PIN" | null; contentHash: string | null; signedByName: string | null; signedAt: string | null;
  reversedByName: string | null; reversedAt: string | null; reversalReason: string | null; printCount: number; lastPrintedAt: string | null;
  notes: string | null; lines: WaybillLine[]; returnableLines: number; nonReturnableLines: number; valueIssued: number;
  acknowledgementText: string; returnableNote: string; nonReturnableNote: string;
  /** Ingredients this waybill added to kitchen stock when it was signed. */
  kitchenSupplies: KitchenSupply[];
  actions: { acknowledge: boolean; acknowledgeWithPin: boolean; reverse: boolean; viewSignature: boolean }; version: number;
};

export type KitchenSupply = {
  ingredientId: string; ingredientName: string | null; unit: string | null; quantity: number; unitCost: number | null; branchId: string | null;
};

export type ReceiptLine = {
  lineNo: number; itemId: string; sku: string | null; itemName: string | null; unitCode: string | null; quantity: number; quantityBase: number;
  baseUnitCode: string | null; unitCost: number; unitCostBase: number; lineValue: number; suppliesKitchen: boolean;
};
export type GoodsReceipt = {
  id: string; number: string; storeId: string; storeName: string; branchId: string | null; branchName: string | null; supplier: string;
  supplierReference: string | null; notes: string | null; totalValue: number; receivedById: string; receivedByName: string | null;
  receivedAt: string; lines: ReceiptLine[];
};
export type ReceiptInput = {
  requestKey: string; storeId: string; supplier: string; supplierReference?: string | null; notes?: string | null;
  lines: { itemId: string; unitId?: string | null; quantity: number; unitCost: number }[];
};

export type Obligation = {
  id: string; status: ObligationStatus; waybillId: string; waybillNo: string | null; waybillSigned: boolean; requisitionId: string;
  requisitionNo: string | null; itemId: string; sku: string; itemName: string; unitCode: string; decimalUnit: boolean; storeId: string;
  storeName: string; branchId: string | null; branchName: string | null; departmentId: string; departmentName: string | null;
  recipientId: string; recipientName: string | null; issuedAt: string | null; qtyIssued: number; qtyReturned: number; qtyWrittenOff: number;
  qtyOutstanding: number; qtyPendingWriteOff: number; expectedReturnDate: string; lastReturnedAt: string | null; overdue: boolean;
  daysOverdue: number; outstandingValue: number | null;
};
export type ReturnLineView = {
  obligationId: string; waybillId: string; waybillNo: string | null; itemId: string; sku: string; itemName: string; unitCode: string;
  quantity: number; condition: ItemCondition; notes: string | null;
};
export type ReturnView = {
  id: string; number: string; storeId: string; storeName: string; branchId: string | null; departmentId: string | null; departmentName: string | null;
  returnedById: string | null; returnedByName: string; receivedById: string; receivedByName: string | null; receivedAt: string; notes: string | null;
  lines: ReturnLineView[];
};
export type ReturnInput = {
  requestKey: string; returnedByUserId?: string | null; returnedByName?: string | null; notes?: string | null;
  lines: { obligationId: string; quantity: number; condition: ItemCondition; notes?: string | null }[];
};
export type WriteOff = {
  id: string; number: string; status: WriteOffStatus; source: WriteOffSource; kind: WriteOffKind; obligationId: string | null;
  waybillNo: string | null; storeId: string; storeName: string; itemId: string; sku: string; itemName: string; unitCode: string; quantity: number;
  unitCost: number | null; value: number | null; reason: string; comments: string | null; responsibleDepartmentId: string | null;
  responsibleDepartmentName: string | null; responsibleUserId: string | null; responsibleUserName: string | null; requestedById: string;
  requestedByName: string | null; requestedAt: string; decidedById: string | null; decidedByName: string | null; decidedAt: string | null;
  decisionComment: string | null; version: number;
};
export type WriteOffInput = {
  source: WriteOffSource; obligationId?: string | null; storeId?: string | null; itemId?: string | null; quantity: number; kind: WriteOffKind;
  reason: string; comments?: string | null; responsibleDepartmentId?: string | null; responsibleUserId?: string | null;
};

export type DashboardTotals = {
  activeItems: number; stores: number; stockValue: number; onLoanValue: number; quarantineValue: number; lowStock: number; outOfStock: number;
  quarantineItems: number; pendingEndorsement: number; pendingApproval: number; awaitingIssue: number; awaitingMyDecision: number;
  outstandingReturnables: number; overdueReturnables: number; dueWithinTwoDays: number; outstandingValue: number; pendingWriteOffs: number;
};
export type StockAlert = { itemId: string; sku: string; name: string; unitCode: string; available: number; reorderLevel: number | null; minLevel: number | null; status: StockStatus };
export type Dashboard = {
  from: string; to: string; totals: DashboardTotals; stockAlerts: StockAlert[]; overdue: Obligation[]; recentMovements: Movement[];
  recentIssues: WaybillSummary[]; recentReturns: ReturnView[]; movementsByType: { label: string; count: number }[];
  requisitionsByDepartment: { label: string; count: number }[]; valueByCategory: { label: string; amount: number }[];
};
export type ReportType =
  | "STOCK_BALANCE" | "LOW_STOCK" | "VALUATION" | "MOVEMENTS" | "REQUISITIONS" | "ISSUES" | "OUTSTANDING_RETURNABLES"
  | "OVERDUE_RETURNABLES" | "RETURNS" | "WRITE_OFFS" | "QUARANTINE";
export type ReportInfo = { type: ReportType; title: string; dated: boolean };
export type ReportTable = { title: string; subtitle: string[]; columns: string[]; rows: (string | number | null)[][]; totals: string[] };
export type ReportFormat = "CSV" | "XLSX" | "PDF";

export type PermissionCatalogue = {
  permissions: { code: string; description: string; managerDefault: boolean; staffDefault: boolean }[];
  presets: { name: string; permissions: string[] }[];
};
export type UserGrants = {
  userId: string; name: string; role: string; branchId: string | null; branchName: string | null;
  rolePermissions: string[]; grantedPermissions: string[];
};

// ---------------------------------------------------------------------------
// Calls
// ---------------------------------------------------------------------------

const auth = (s: StaffSession) => ({ token: s.accessToken });
const send = (s: StaffSession, method: "POST" | "PUT", body: unknown) => ({ token: s.accessToken, method, body });

type QueryValue = string | number | boolean | undefined | null;
export function query(params: Record<string, QueryValue>): string {
  const search = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== "" && value !== false) search.set(key, String(value));
  });
  const text = search.toString();
  return text ? `?${text}` : "";
}

export const getStoreAccess = (s: StaffSession) => apiRequest<StoreAccess>("/store/me/access", auth(s));

export const getSettings = (s: StaffSession) => apiRequest<Settings>("/store/settings", auth(s));
export const saveSettings = (s: StaffSession, body: Omit<Settings, "updatedAt">) => apiRequest<Settings>("/store/settings", send(s, "PUT", body));

export const getUnits = (s: StaffSession) => apiRequest<Unit[]>("/store/units", auth(s));
export const saveUnit = (s: StaffSession, id: string | null, body: UnitInput) =>
  apiRequest<Unit>(id ? `/store/units/${id}` : "/store/units", send(s, id ? "PUT" : "POST", body));
export const getCategories = (s: StaffSession) => apiRequest<Category[]>("/store/categories", auth(s));
export const saveCategory = (s: StaffSession, id: string | null, body: CategoryInput) =>
  apiRequest<Category>(id ? `/store/categories/${id}` : "/store/categories", send(s, id ? "PUT" : "POST", body));

export const getStores = (s: StaffSession, q: { branchId?: string; includeInactive?: boolean } = {}) =>
  apiRequest<Store[]>(`/store/stores${query(q)}`, auth(s));
export const saveStore = (s: StaffSession, id: string | null, body: StoreInput) =>
  apiRequest<Store>(id ? `/store/stores/${id}` : "/store/stores", send(s, id ? "PUT" : "POST", body));

export const getDepartments = (s: StaffSession, branchId?: string) =>
  apiRequest<DepartmentOption[]>(`/store/directory/departments${query({ branchId })}`, auth(s));
export const getStaff = (s: StaffSession, q: { branchId?: string; departmentId?: string; q?: string } = {}) =>
  apiRequest<StaffOption[]>(`/store/directory/staff${query(q)}`, auth(s));

export type ItemFilters = {
  q?: string; categoryId?: string; classification?: Classification | ""; active?: boolean | ""; stock?: StockStatus | "";
  branchId?: string; storeId?: string; page?: number; size?: number;
};
export const getItems = (s: StaffSession, f: ItemFilters) => apiRequest<Page<Item>>(`/store/items${query(f as Record<string, QueryValue>)}`, auth(s));
export const getItemOptions = (s: StaffSession, storeId?: string, q?: string) =>
  apiRequest<ItemOption[]>(`/store/items/options${query({ storeId, q })}`, auth(s));
export const getItem = (s: StaffSession, id: string) => apiRequest<ItemDetail>(`/store/items/${id}`, auth(s));
export const saveItem = (s: StaffSession, id: string | null, body: ItemInput) =>
  apiRequest<ItemDetail>(id ? `/store/items/${id}` : "/store/items", send(s, id ? "PUT" : "POST", body));

export type BalanceFilters = { branchId?: string; storeId?: string; categoryId?: string; q?: string; stock?: StockStatus | ""; quarantineOnly?: boolean; page?: number; size?: number };
export const getBalances = (s: StaffSession, f: BalanceFilters) => apiRequest<Page<Balance>>(`/store/balances${query(f)}`, auth(s));
export const recordOpening = (s: StaffSession, body: { storeId: string; itemId: string; quantity: number; unitId?: string | null; unitCost?: number | null; note?: string }) =>
  apiRequest<MovementResult>("/store/stock/opening", send(s, "POST", body));
export const recordAdjustment = (s: StaffSession, body: {
  storeId: string; itemId: string; type: "STOCK_ADJUSTMENT" | "WASTAGE"; quantity?: number | null; countedQuantity?: number | null; unitId?: string | null; reason: string;
}) => apiRequest<MovementResult>("/store/stock/adjustments", send(s, "POST", body));
export const releaseQuarantine = (s: StaffSession, body: { storeId: string; itemId: string; quantity: number; reason: string }) =>
  apiRequest<MovementResult>("/store/stock/quarantine/release", send(s, "POST", body));

export type MovementFilters = {
  branchId?: string; storeId?: string; itemId?: string; type?: MovementType | ""; departmentId?: string; from?: string; to?: string;
  reference?: string; page?: number; size?: number;
};
export const getMovements = (s: StaffSession, f: MovementFilters) => apiRequest<Page<Movement>>(`/store/movements${query(f)}`, auth(s));

export type ReceiptFilters = { branchId?: string; storeId?: string; from?: string; to?: string; q?: string; page?: number; size?: number };
export const getReceipts = (s: StaffSession, f: ReceiptFilters) => apiRequest<Page<GoodsReceipt>>(`/store/receipts${query(f)}`, auth(s));
export const getReceipt = (s: StaffSession, id: string) => apiRequest<GoodsReceipt>(`/store/receipts/${id}`, auth(s));
export const receiveGoods = (s: StaffSession, body: ReceiptInput) => apiRequest<GoodsReceipt>("/store/receipts", send(s, "POST", body));

export type RequisitionFilters = {
  status?: RequisitionStatus | ""; scope?: "mine" | "approvals" | "issue" | "all" | ""; storeId?: string; departmentId?: string;
  branchId?: string; q?: string; from?: string; to?: string; page?: number; size?: number;
};
export const getRequisitions = (s: StaffSession, f: RequisitionFilters) =>
  apiRequest<Page<RequisitionSummary>>(`/store/requisitions${query(f)}`, auth(s));
export const getRequisition = (s: StaffSession, id: string) => apiRequest<RequisitionDetail>(`/store/requisitions/${id}`, auth(s));
export const createRequisition = (s: StaffSession, body: RequisitionInput) =>
  apiRequest<RequisitionDetail>("/store/requisitions", send(s, "POST", body));
export const updateRequisition = (s: StaffSession, id: string, body: RequisitionInput) =>
  apiRequest<RequisitionDetail>(`/store/requisitions/${id}`, send(s, "PUT", body));
export type RequisitionAction = "submit" | "endorse" | "reject" | "cancel" | "close-remaining";
export const requisitionAction = (s: StaffSession, id: string, action: RequisitionAction, body: { comment?: string; version?: number }) =>
  apiRequest<RequisitionDetail>(`/store/requisitions/${id}/${action}`, send(s, "POST", body));
export const approveRequisition = (s: StaffSession, id: string, body: { lines: { lineId: string; approvedQuantity: number }[]; comment?: string; version?: number }) =>
  apiRequest<RequisitionDetail>(`/store/requisitions/${id}/approve`, send(s, "POST", body));
export const issueStock = (s: StaffSession, id: string, body: IssueInput) =>
  apiRequest<WaybillDocument>(`/store/requisitions/${id}/issue`, send(s, "POST", body));

export type WaybillFilters = {
  status?: WaybillStatus | ""; storeId?: string; departmentId?: string; branchId?: string; q?: string; from?: string; to?: string;
  mine?: boolean; returnablesOnly?: boolean; page?: number; size?: number;
};
export const getWaybills = (s: StaffSession, f: WaybillFilters) => apiRequest<Page<WaybillSummary>>(`/store/waybills${query(f)}`, auth(s));
export const getWaybill = (s: StaffSession, id: string) => apiRequest<WaybillDocument>(`/store/waybills/${id}`, auth(s));
export const acknowledgeWaybill = (s: StaffSession, id: string, body: { signature: string; recipientPin?: string; version?: number }) =>
  apiRequest<WaybillDocument>(`/store/waybills/${id}/acknowledge`, send(s, "POST", body));
export const recordWaybillPrint = (s: StaffSession, id: string) => apiRequest<WaybillDocument>(`/store/waybills/${id}/print`, send(s, "POST", {}));
export const reverseWaybill = (s: StaffSession, id: string, reason: string) =>
  apiRequest<WaybillDocument>(`/store/waybills/${id}/reverse`, send(s, "POST", { reason }));
export const downloadWaybillPdf = (s: StaffSession, id: string, number: string): Promise<DownloadedFile> =>
  downloadFile(s, `/store/waybills/${id}/pdf`, `${number}.pdf`);
export const downloadSignature = (s: StaffSession, id: string): Promise<DownloadedFile> =>
  downloadFile(s, `/store/waybills/${id}/signature`, "signature.png");

export type ObligationFilters = {
  state?: "open" | "overdue" | "closed" | "all"; branchId?: string; storeId?: string; departmentId?: string; recipientId?: string;
  waybillId?: string; q?: string; dueFrom?: string; dueTo?: string; mine?: boolean; page?: number; size?: number;
};
export const getObligations = (s: StaffSession, f: ObligationFilters) => apiRequest<Page<Obligation>>(`/store/obligations${query(f)}`, auth(s));
export type ReturnFilters = { branchId?: string; storeId?: string; departmentId?: string; from?: string; to?: string; q?: string; page?: number; size?: number };
export const getReturns = (s: StaffSession, f: ReturnFilters) => apiRequest<Page<ReturnView>>(`/store/returns${query(f)}`, auth(s));
export const recordReturn = (s: StaffSession, body: ReturnInput) => apiRequest<ReturnView>("/store/returns", send(s, "POST", body));

export type WriteOffFilters = { status?: WriteOffStatus | ""; branchId?: string; storeId?: string; from?: string; to?: string; page?: number; size?: number };
export const getWriteOffs = (s: StaffSession, f: WriteOffFilters) => apiRequest<Page<WriteOff>>(`/store/write-offs${query(f)}`, auth(s));
export const requestWriteOff = (s: StaffSession, body: WriteOffInput) => apiRequest<WriteOff>("/store/write-offs", send(s, "POST", body));
export const decideWriteOff = (s: StaffSession, id: string, decision: "approve" | "reject", body: { comment?: string; version?: number }) =>
  apiRequest<WriteOff>(`/store/write-offs/${id}/${decision}`, send(s, "POST", body));

export type DashboardFilters = { branchId?: string; storeId?: string; departmentId?: string; categoryId?: string; from?: string; to?: string };
export const getDashboard = (s: StaffSession, f: DashboardFilters) => apiRequest<Dashboard>(`/store/dashboard${query(f)}`, auth(s));
export const getReportCatalogue = (s: StaffSession) => apiRequest<ReportInfo[]>("/store/reports", auth(s));
export const getReport = (s: StaffSession, type: ReportType, f: DashboardFilters) =>
  apiRequest<ReportTable>(`/store/reports/${type}${query(f)}`, auth(s));
export const exportReport = (s: StaffSession, type: ReportType, format: ReportFormat, f: DashboardFilters): Promise<DownloadedFile> =>
  downloadFile(s, `/store/reports/${type}/export${query({ ...f, format })}`, `store-${type.toLowerCase()}.${format.toLowerCase()}`);

export const getPermissionCatalogue = (s: StaffSession) => apiRequest<PermissionCatalogue>("/store/access/permissions", auth(s));
export const getGrants = (s: StaffSession) => apiRequest<UserGrants[]>("/store/access/grants", auth(s));
export const saveGrants = (s: StaffSession, userId: string, permissions: string[]) =>
  apiRequest<UserGrants>(`/store/access/grants/${userId}`, send(s, "PUT", { permissions }));

export function newRequestKey(): string {
  if (typeof crypto !== "undefined" && typeof crypto.randomUUID === "function") return crypto.randomUUID();
  const bytes = new Uint8Array(16);
  crypto.getRandomValues(bytes);
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

/** Quantities come back with three decimals; show them plainly. */
export function qty(value: number | null | undefined): string {
  if (value === null || value === undefined) return "—";
  return Number(value).toLocaleString(undefined, { maximumFractionDigits: 3 });
}
