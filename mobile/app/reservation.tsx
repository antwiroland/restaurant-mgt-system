import { useEffect, useState } from 'react';
import {
  View, Text, FlatList, TouchableOpacity, StyleSheet,
  TextInput, Modal, Alert, ActivityIndicator, ScrollView,
} from 'react-native';
import {
  createReservation as apiCreate,
  fetchMyReservations,
  cancelReservation as apiCancel,
  lookupReservationByCode,
  cancelReservationByCode,
} from '../src/api/reservation';
import { useAuthStore } from '../src/store/auth';
import type { PublicReservation, Reservation } from '../src/types/api';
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

  function cancelGuest() {
    Alert.alert('Cancel', 'Cancel this reservation?', [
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
                Ref {guestBooking.reference} | Party of {guestBooking.partySize} | {guestBooking.status.replace('_', ' ')}
              </Text>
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
                Party of {reservation.partySize} | {reservation.durationMins} mins | {reservation.status}
              </Text>
              {reservation.notes ? <Text style={styles.cardNotes}>{reservation.notes}</Text> : null}
              {reservation.manageCode && (reservation.status === 'PENDING' || reservation.status === 'CONFIRMED') ? (
                <Text style={styles.cardMeta} selectable>
                  Ref {reservation.reference} | Code {reservation.manageCode}
                </Text>
              ) : null}
              {reservation.status === 'PENDING' || reservation.status === 'CONFIRMED' ? (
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
