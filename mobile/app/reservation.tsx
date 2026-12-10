import { useEffect, useState } from 'react';
import {
  View, Text, FlatList, TouchableOpacity, StyleSheet,
  TextInput, Modal, Alert, ActivityIndicator, ScrollView, Linking,
} from 'react-native';
import {
  createReservation as apiCreate,
  fetchMyReservations,
  cancelReservation as apiCancel,
  lookupReservationByCode,
  cancelReservationByCode,
  payDepositByCode,
  verifyDepositByCode,
} from '../src/api/reservation';
import { useAuthStore } from '../src/store/auth';
import type { CancellationQuote, DepositStatus, PublicReservation, Reservation, ReservationStatus } from '../src/types/api';

const ACTIVE: ReservationStatus[] = ['PENDING_PAYMENT', 'PENDING', 'CONFIRMED'];

const DEPOSIT_LABEL: Record<DepositStatus, string> = {
  NONE: 'No deposit',
  DUE: 'Deposit due',
  PAID: 'Deposit paid',
  APPLIED: 'Taken off your bill',
  REFUNDED: 'Deposit refunded',
  RETAINED: 'Deposit kept as a fee',
  PARTIALLY_REFUNDED: 'Deposit partly refunded',
};

function ghs(value: number | null | undefined) {
  return `GHS ${Number(value ?? 0).toFixed(2)}`;
}

function statusText(status: ReservationStatus) {
  return status === 'PENDING_PAYMENT' ? 'AWAITING DEPOSIT' : status.replace('_', ' ');
}

/** What cancelling now does to the deposit, in words (amounts from the server). */
function cancellationText(quote?: CancellationQuote | null) {
  if (!quote) return 'Cancel this reservation?';
  const parts: string[] = [];
  if (quote.refund > 0) parts.push(`${ghs(quote.refund)} will be refunded`);
  if (quote.kept > 0) parts.push(`${ghs(quote.kept)} will be kept as a fee`);
  if (quote.owed > 0) parts.push(`${ghs(quote.owed)} will be recorded as owed`);
  return parts.length ? `Cancel this reservation? ${parts.join(', ')}.` : 'Cancel this reservation?';
}
import { colors } from '../src/theme';

export default function ReservationScreen() {
  const { isAuthenticated } = useAuthStore();
  const [reservations, setReservations] = useState<Reservation[]>([]);
  const [loading, setLoading] = useState(true);
  const [showForm, setShowForm] = useState(false);
  const [form, setForm] = useState({
    tableId: '', customerName: '', customerPhone: '',
    partySize: '2', reservedAt: '', durationMins: '90', notes: '',
  });
  const [lookupCode, setLookupCode] = useState('');
  const [guestBooking, setGuestBooking] = useState<PublicReservation | null>(null);
  const [lookupError, setLookupError] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [momoPhone, setMomoPhone] = useState('');
  const [depositPaymentId, setDepositPaymentId] = useState<string | null>(null);
  const [depositBusy, setDepositBusy] = useState(false);

  useEffect(() => {
    if (isAuthenticated) {
      void load();
    } else {
      setLoading(false);
    }
  }, [isAuthenticated]);

  async function load() {
    setLoading(true);
    try {
      setReservations(isAuthenticated ? await fetchMyReservations() : []);
    } catch {}
    setLoading(false);
  }

  async function lookupGuest(code = lookupCode) {
    setLookupError('');
    if (!code.trim()) {
      setLookupError('Enter the reservation code from your SMS');
      return;
    }
    try {
      setGuestBooking(await lookupReservationByCode(code.trim()));
    } catch (e: any) {
      setGuestBooking(null);
      setLookupError(e?.response?.data?.message ?? 'Reservation not found');
    }
  }

  async function payDeposit(code: string, method: 'MOBILE_MONEY' | 'CARD') {
    if (method === 'MOBILE_MONEY' && !/^\+?[0-9\s-]{7,20}$/.test(momoPhone.trim())) {
      Alert.alert('Mobile Money', 'Enter the Mobile Money number to charge');
      return;
    }
    setDepositBusy(true);
    try {
      const started = await payDepositByCode(code, method, method === 'MOBILE_MONEY' ? momoPhone.replace(/\s+/g, '') : undefined);
      setDepositPaymentId(started.paymentId);
      if (method === 'CARD' && started.authorizationUrl) {
        await Linking.openURL(started.authorizationUrl);
      } else {
        Alert.alert('Approve on your phone', started.message || "Approve the payment prompt, then tap \u201cI've paid\u201d.");
      }
    } catch (e: any) {
      Alert.alert('Error', e?.response?.data?.message ?? 'Could not start the payment');
    } finally {
      setDepositBusy(false);
    }
  }

  async function checkDeposit(code: string) {
    if (!depositPaymentId) return;
    setDepositBusy(true);
    try {
      const next = await verifyDepositByCode(code, depositPaymentId);
      setGuestBooking(next);
      if (next.deposit?.status === 'DUE') {
        Alert.alert('Not received yet', 'If you approved the payment, give it a minute and check again.');
      } else {
        setDepositPaymentId(null);
        if (isAuthenticated) void load();
      }
    } catch (e: any) {
      Alert.alert('Error', e?.response?.data?.message ?? 'Could not check the payment');
    } finally {
      setDepositBusy(false);
    }
  }

  function cancelGuest() {
    Alert.alert('Cancel', cancellationText(guestBooking?.deposit?.ifCancelledNow), [
      { text: 'No', style: 'cancel' },
      {
        text: 'Yes', style: 'destructive',
        onPress: async () => {
          try {
            setGuestBooking(await cancelReservationByCode(lookupCode.trim()));
          } catch (e: any) {
            Alert.alert('Error', e?.response?.data?.message ?? 'Cannot cancel');
          }
        },
      },
    ]);
  }

  async function handleCreate() {
    if (!form.tableId || !form.customerName || !form.reservedAt) {
      Alert.alert('Error', 'Fill in all required fields');
      return;
    }
    setSubmitting(true);
    try {
      const created = await apiCreate({
        tableId: form.tableId,
        customerName: form.customerName,
        customerPhone: form.customerPhone,
        partySize: parseInt(form.partySize, 10),
        reservedAt: form.reservedAt,
        durationMins: parseInt(form.durationMins, 10),
        notes: form.notes,
      });
      setShowForm(false);
      void load();
      if (!isAuthenticated && created.manageCode) {
        setLookupCode(created.manageCode);
        void lookupGuest(created.manageCode);
      }
      Alert.alert(
        'Reservation made',
        created.manageCode
          ? `Your reservation code is ${created.manageCode}. We have also sent it by SMS. Use it to view or cancel your booking.`
            + (created.status === 'PENDING_PAYMENT'
              ? ` Pay the ${ghs(created.depositRequired)} deposit${created.paymentDueBy ? ` by ${new Date(created.paymentDueBy).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}` : ''} to keep your table.`
              : '')
          : 'Your reservation has been made!',
      );
    } catch (e: any) {
      Alert.alert('Error', e?.response?.data?.message ?? 'Could not make reservation');
    } finally {
      setSubmitting(false);
    }
  }

  async function handleCancel(id: string) {
    Alert.alert('Cancel', 'Cancel this reservation?', [
      { text: 'No', style: 'cancel' },
      {
        text: 'Yes', style: 'destructive',
        onPress: async () => {
          try {
            await apiCancel(id);
            void load();
          } catch (e: any) {
            Alert.alert('Error', e?.response?.data?.message ?? 'Cannot cancel');
          }
        },
      },
    ]);
  }

  return (
    <View style={styles.container}>
      {!isAuthenticated && (
        <View style={styles.lookupCard}>
          <Text style={styles.lookupTitle}>Find your reservation</Text>
          <TextInput
            style={styles.lookupInput}
            placeholder="Reservation code, e.g. RSV-7KQ4M-2XD9P"
            value={lookupCode}
            onChangeText={setLookupCode}
            autoCapitalize="characters"
            autoCorrect={false}
          />
          <TouchableOpacity style={styles.lookupBtn} onPress={() => void lookupGuest()}>
            <Text style={styles.lookupBtnText}>Find reservation</Text>
          </TouchableOpacity>
          {lookupError ? <Text style={styles.lookupError}>{lookupError}</Text> : null}
          {guestBooking ? (
            <View style={styles.guestResult}>
              <Text style={styles.cardTitle}>
                Table {guestBooking.tableNumber} | {new Date(guestBooking.reservedAt).toLocaleString()}
              </Text>
              <Text style={styles.cardMeta}>
                Ref {guestBooking.reference} | Party of {guestBooking.partySize} | {statusText(guestBooking.status)}
              </Text>
              {guestBooking.deposit && guestBooking.deposit.required > 0 ? (
                <Text style={styles.cardMeta}>
                  Deposit {ghs(guestBooking.deposit.required)} | {DEPOSIT_LABEL[guestBooking.deposit.status]}
                  {guestBooking.status === 'PENDING_PAYMENT' && guestBooking.deposit.payBy
                    ? ` | pay by ${new Date(guestBooking.deposit.payBy).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}`
                    : ''}
                </Text>
              ) : null}
              {guestBooking.deposit?.policy ? <Text style={styles.cardMeta}>{guestBooking.deposit.policy}</Text> : null}
              {guestBooking.deposit?.status === 'DUE' && guestBooking.cancellable ? (
                <View>
                  <TextInput
                    style={styles.lookupInput}
                    placeholder="Mobile Money number"
                    keyboardType="phone-pad"
                    value={momoPhone}
                    onChangeText={setMomoPhone}
                  />
                  <TouchableOpacity style={styles.lookupBtn} disabled={depositBusy} onPress={() => void payDeposit(lookupCode.trim(), 'MOBILE_MONEY')}>
                    <Text style={styles.lookupBtnText}>Pay {ghs(guestBooking.deposit.required)} with Mobile Money</Text>
                  </TouchableOpacity>
                  <TouchableOpacity style={[styles.lookupBtn, { marginTop: 8 }]} disabled={depositBusy} onPress={() => void payDeposit(lookupCode.trim(), 'CARD')}>
                    <Text style={styles.lookupBtnText}>Pay with card</Text>
                  </TouchableOpacity>
                  {depositPaymentId ? (
                    <TouchableOpacity style={[styles.lookupBtn, { marginTop: 8 }]} disabled={depositBusy} onPress={() => void checkDeposit(lookupCode.trim())}>
                      <Text style={styles.lookupBtnText}>I&apos;ve paid</Text>
                    </TouchableOpacity>
                  ) : null}
                </View>
              ) : null}
              <Text style={styles.cardMeta}>For {guestBooking.customerName} ({guestBooking.customerPhoneMasked})</Text>
              {guestBooking.cancellable ? (
                <TouchableOpacity onPress={cancelGuest}>
                  <Text style={styles.cancelLink}>Cancel reservation</Text>
                </TouchableOpacity>
              ) : null}
            </View>
          ) : null}
        </View>
      )}

      <TouchableOpacity style={styles.addBtn} onPress={() => setShowForm(true)}>
        <Text style={styles.addBtnText}>+ New Reservation</Text>
      </TouchableOpacity>

      {loading ? (
        <ActivityIndicator size="large" color={colors.brand} style={{ flex: 1 }} />
      ) : reservations.length === 0 ? (
        <View style={styles.center}>
          <Text style={styles.empty}>No reservations</Text>
        </View>
      ) : (
        <FlatList
          data={reservations}
          keyExtractor={(reservation) => reservation.id}
          renderItem={({ item: reservation }) => (
            <View style={styles.card}>
              <Text style={styles.cardTitle}>
                Table {reservation.tableNumber} | {new Date(reservation.reservedAt).toLocaleString()}
              </Text>
              <Text style={styles.cardMeta}>
                Party of {reservation.partySize} | {reservation.durationMins} mins | {statusText(reservation.status)}
              </Text>
              {(reservation.depositRequired ?? 0) > 0 && reservation.depositStatus ? (
                <Text style={styles.cardMeta}>
                  Deposit {ghs(reservation.depositRequired)} | {DEPOSIT_LABEL[reservation.depositStatus]}
                </Text>
              ) : null}
              {reservation.depositStatus === 'DUE' && reservation.manageCode && ACTIVE.includes(reservation.status) ? (
                <TouchableOpacity disabled={depositBusy} onPress={() => void payDeposit(reservation.manageCode!, 'CARD')}>
                  <Text style={styles.cardMeta}>Pay deposit by card</Text>
                </TouchableOpacity>
              ) : null}
              {reservation.notes ? <Text style={styles.cardNotes}>{reservation.notes}</Text> : null}
              {reservation.manageCode && ACTIVE.includes(reservation.status) ? (
                <Text style={styles.cardMeta} selectable>
                  Ref {reservation.reference} | Code {reservation.manageCode}
                </Text>
              ) : null}
              {ACTIVE.includes(reservation.status) ? (
                <TouchableOpacity onPress={() => void handleCancel(reservation.id)}>
                  <Text style={styles.cancelLink}>Cancel reservation</Text>
                </TouchableOpacity>
              ) : null}
            </View>
          )}
          contentContainerStyle={{ padding: 12 }}
        />
      )}

      <Modal visible={showForm} animationType="slide" presentationStyle="pageSheet">
        <ScrollView style={styles.modal}>
          <Text style={styles.modalTitle}>New Reservation</Text>
          {[
            { label: 'Table ID *', key: 'tableId', placeholder: 'uuid' },
            { label: 'Your Name *', key: 'customerName', placeholder: 'Kofi Mensah' },
            { label: 'Your Phone', key: 'customerPhone', placeholder: '+233...' },
            { label: 'Party Size', key: 'partySize', placeholder: '2' },
            { label: 'Date & Time * (ISO)', key: 'reservedAt', placeholder: '2026-03-25T19:00:00Z' },
            { label: 'Duration (mins)', key: 'durationMins', placeholder: '90' },
            { label: 'Notes', key: 'notes', placeholder: 'Anniversary dinner' },
          ].map(({ label, key, placeholder }) => (
            <View key={key} style={styles.field}>
              <Text style={styles.fieldLabel}>{label}</Text>
              <TextInput
                style={styles.fieldInput}
                placeholder={placeholder}
                value={(form as Record<string, string>)[key]}
                onChangeText={(value) => setForm((current) => ({ ...current, [key]: value }))}
              />
            </View>
          ))}

          <TouchableOpacity style={styles.submitBtn} onPress={handleCreate} disabled={submitting}>
            {submitting ? <ActivityIndicator color={colors.white} /> : <Text style={styles.submitBtnText}>Reserve</Text>}
          </TouchableOpacity>

          <TouchableOpacity style={styles.closeBtn} onPress={() => setShowForm(false)}>
            <Text style={styles.closeBtnText}>Cancel</Text>
          </TouchableOpacity>
        </ScrollView>
      </Modal>
    </View>
  );
}

const styles = StyleSheet.create({
  container: { flex: 1, backgroundColor: colors.canvas },
  addBtn: { margin: 12, backgroundColor: colors.brand, borderRadius: 10, padding: 14, alignItems: 'center' },
  addBtnText: { color: colors.white, fontWeight: '700', fontSize: 15 },
  lookupCard: { backgroundColor: colors.white, margin: 12, borderRadius: 12, padding: 16 },
  lookupTitle: { fontSize: 15, fontWeight: '700', color: colors.ink, marginBottom: 10 },
  lookupInput: {
    borderWidth: 1, borderColor: colors.lineStrong, borderRadius: 8,
    padding: 12, fontSize: 15, marginBottom: 10,
  },
  lookupBtn: { backgroundColor: colors.line, borderRadius: 10, padding: 12, alignItems: 'center' },
  lookupBtnText: { color: colors.inkSoft, fontWeight: '700', fontSize: 14 },
  lookupError: { color: colors.danger, fontSize: 13, marginTop: 8 },
  guestResult: { marginTop: 12, borderTopWidth: 1, borderTopColor: colors.line, paddingTop: 12 },
  center: { flex: 1, justifyContent: 'center', alignItems: 'center' },
  empty: { color: colors.inkMuted, fontSize: 16 },
  card: {
    backgroundColor: colors.white, borderRadius: 12, padding: 14, marginBottom: 10,
    shadowColor: colors.black, shadowOpacity: 0.05, shadowRadius: 3, elevation: 1,
  },
  cardTitle: { fontSize: 15, fontWeight: '700', color: colors.ink, marginBottom: 4 },
  cardMeta: { fontSize: 13, color: colors.inkMuted, marginBottom: 4 },
  cardNotes: { fontSize: 13, color: colors.inkSoft, marginBottom: 4, fontStyle: 'italic' },
  cancelLink: { color: colors.danger, fontSize: 13, marginTop: 4 },
  modal: { flex: 1, padding: 20, backgroundColor: colors.white },
  modalTitle: { fontSize: 22, fontWeight: '700', color: colors.ink, marginBottom: 20, marginTop: 12 },
  field: { marginBottom: 16 },
  fieldLabel: { fontSize: 13, fontWeight: '600', color: colors.inkSoft, marginBottom: 6 },
  fieldInput: {
    borderWidth: 1, borderColor: colors.lineStrong, borderRadius: 8,
    padding: 12, fontSize: 15,
  },
  submitBtn: { backgroundColor: colors.brand, borderRadius: 10, padding: 16, alignItems: 'center', marginBottom: 12 },
  submitBtnText: { color: colors.white, fontWeight: '700', fontSize: 16 },
  closeBtn: { borderWidth: 1, borderColor: colors.lineStrong, borderRadius: 10, padding: 14, alignItems: 'center' },
  closeBtnText: { color: colors.inkSoft, fontWeight: '600', fontSize: 15 },
});
