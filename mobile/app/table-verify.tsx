import { useEffect, useRef, useState } from 'react';
import { ActivityIndicator, KeyboardAvoidingView, Platform, StyleSheet, Text, TextInput, TouchableOpacity, View } from 'react-native';
import { router, useLocalSearchParams } from 'expo-router';
import { linkTableSession, verifyTableAccess } from '../src/api/tables';
import { fetchPublicTableTracking } from '../src/api/orders';
import { fetchRestaurantProfile } from '../src/api/profile';
import { useAuthStore } from '../src/store/auth';
import { useCartStore } from '../src/store/cart';
import { TABLE_OCCUPIED_MESSAGE, clearTableAccess, loadTableAccess } from '../src/tableAccess';
import { colors } from '../src/theme';

type Params = { token: string; tableId: string; number: string; status: string; occupied?: string };

/** Same rule as the server: an optional +, then 9 to 20 digits, spaces, brackets or dashes, with at least 9 digits. */
function validPhone(phone: string): boolean {
  const trimmed = phone.trim();
  return /^\+?[0-9 ()-]{9,20}$/.test(trimmed) && trimmed.replace(/\D/g, '').length >= 9;
}

/**
 * After scanning a table's QR code: the guest enters their phone number before the table opens. When another party is
 * at the table the server compares it with that session's number; nothing about the table's orders is loaded first.
 */
export default function TableVerifyScreen() {
  const params = useLocalSearchParams<Params>();
  const occupied = params.occupied === '1';
  const accountPhone = useAuthStore((s) => s.phone);
  const { setTable } = useCartStore();
  const [restaurant, setRestaurant] = useState('');
  const [phone, setPhone] = useState(accountPhone ?? '');
  const [fieldError, setFieldError] = useState('');
  const [error, setError] = useState('');
  const [denied, setDenied] = useState(false);
  const [busy, setBusy] = useState(false);
  const [checking, setChecking] = useState(true);
  // Set synchronously: a second tap before the button re-renders as disabled never sends a second check,
  // and the table opens (navigates) once.
  const submitting = useRef(false);
  const opened = useRef(false);

  function open() {
    if (opened.current) return;
    opened.current = true;
    setTable(params.tableId, params.number, params.token, params.status);
    linkTableSession(params.token).catch(() => undefined);
    router.replace('/(tabs)/menu');
  }

  useEffect(() => {
    fetchRestaurantProfile().then((p) => setRestaurant(p.name)).catch(() => undefined);
    // Already verified for this table on this device and the server still accepts it: go straight in.
    let cancelled = false;
    void (async () => {
      const stored = await loadTableAccess(params.token);
      if (stored) {
        try {
          await fetchPublicTableTracking(params.token);
          if (!cancelled) open();
          return;
        } catch {
          await clearTableAccess(params.token);
        }
      }
      if (!cancelled) setChecking(false);
    })();
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [params.token]);

  async function submit() {
    if (submitting.current) return;
    if (!validPhone(phone)) {
      setFieldError('Enter your phone number, e.g. 024 123 4567');
      return;
    }
    submitting.current = true;
    setBusy(true);
    setError('');
    try {
      await verifyTableAccess(params.token, phone.trim());
      open();
    } catch (err) {
      const status = (err as { response?: { status?: number; data?: { message?: string } } }).response?.status;
      const message = (err as { response?: { data?: { message?: string } } }).response?.data?.message;
      if (status === 403) {
        setDenied(true);
      } else if (status === 400) {
        setFieldError(message ?? 'Enter a valid phone number');
      } else if (status === 429) {
        setError('Too many attempts from this device. Please wait a minute, then tap Continue again.');
      } else if (status === undefined) {
        // no answer at all: the number stays, nothing is retried automatically
        setError("We couldn't reach the restaurant. Check your connection, then tap Continue to try again.");
      } else {
        setError(message ?? 'Could not check the number. Please try again.');
      }
    } finally {
      submitting.current = false;
      setBusy(false);
    }
  }

  if (checking) {
    return <ActivityIndicator size="large" color={colors.brand} style={{ flex: 1, marginTop: 40 }} />;
  }

  return (
    <KeyboardAvoidingView style={styles.container} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
      <View style={styles.header}>
        <Text style={styles.restaurant} numberOfLines={1}>{restaurant}</Text>
        <View style={styles.tableBadge}>
          <Text style={styles.tableLabel}>TABLE</Text>
          <Text style={styles.tableNumber}>{params.number}</Text>
        </View>
      </View>

      <View style={styles.card}>
        {denied ? (
          <>
            <Text style={styles.title} accessibilityRole="alert">{TABLE_OCCUPIED_MESSAGE}</Text>
            <TouchableOpacity style={styles.primary} onPress={() => router.replace('/qr-scan')} accessibilityRole="button">
              <Text style={styles.primaryText}>Scan another table</Text>
            </TouchableOpacity>
            <TouchableOpacity style={styles.secondary} onPress={() => { setDenied(false); setPhone(''); }} accessibilityRole="button">
              <Text style={styles.secondaryText}>Try a different number</Text>
            </TouchableOpacity>
          </>
        ) : (
          <>
            <Text style={styles.title}>{occupied ? 'This table is currently occupied.' : `Welcome to table ${params.number}`}</Text>
            <Text style={styles.body}>
              {occupied
                ? 'If you are sitting here, enter the phone number your table ordered with to see your orders and keep ordering.'
                : 'Enter your phone number to order. We use it to reach you about your order.'}
            </Text>
            <Text style={styles.label}>Phone number</Text>
            <TextInput
              style={[styles.input, fieldError ? styles.inputError : null]}
              value={phone}
              onChangeText={(value) => { setPhone(value); setFieldError(''); }}
              placeholder="024 123 4567"
              keyboardType="phone-pad"
              autoComplete="tel"
              editable={!busy}
              accessibilityLabel="Phone number"
            />
            {fieldError ? <Text style={styles.fieldError} accessibilityRole="alert">{fieldError}</Text> : null}
            {error ? <Text style={styles.error} accessibilityRole="alert">{error}</Text> : null}
            <TouchableOpacity style={[styles.primary, busy ? styles.disabled : null]} onPress={submit} disabled={busy} accessibilityRole="button">
              {busy ? <ActivityIndicator color={colors.white} /> : <Text style={styles.primaryText}>Continue</Text>}
            </TouchableOpacity>
            {occupied ? (
              <TouchableOpacity style={styles.secondary} onPress={() => router.replace('/qr-scan')} accessibilityRole="button">
                <Text style={styles.secondaryText}>Scan another table</Text>
              </TouchableOpacity>
            ) : null}
          </>
        )}
      </View>
    </KeyboardAvoidingView>
  );
}

const styles = StyleSheet.create({
  container: { flex: 1, backgroundColor: colors.canvas },
  header: {
    backgroundColor: colors.espresso, paddingHorizontal: 20, paddingVertical: 18,
    flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 12,
  },
  restaurant: { color: colors.espressoInk, fontSize: 18, fontWeight: '700', flex: 1 },
  tableBadge: { backgroundColor: colors.espressoRaised, borderRadius: 12, paddingHorizontal: 14, paddingVertical: 8, alignItems: 'center' },
  tableLabel: { color: colors.espressoSoft, fontSize: 10, fontWeight: '700', letterSpacing: 1.5 },
  tableNumber: { color: colors.gold, fontSize: 24, fontWeight: '800' },
  card: {
    margin: 16, padding: 20, borderRadius: 16, backgroundColor: colors.surface,
    borderWidth: 1, borderColor: colors.line, gap: 10,
  },
  title: { fontSize: 20, fontWeight: '800', color: colors.ink },
  body: { fontSize: 14, color: colors.inkSoft, lineHeight: 20 },
  label: { fontSize: 13, fontWeight: '600', color: colors.ink, marginTop: 6 },
  input: {
    borderWidth: 1, borderColor: colors.lineStrong, borderRadius: 10, paddingHorizontal: 14, paddingVertical: 12,
    fontSize: 16, color: colors.ink, backgroundColor: colors.surface,
  },
  inputError: { borderColor: colors.danger },
  fieldError: { color: colors.dangerOn, fontSize: 13 },
  error: { color: colors.dangerOn, fontSize: 14, backgroundColor: colors.dangerSubtle, padding: 10, borderRadius: 8 },
  primary: { backgroundColor: colors.brand, borderRadius: 10, paddingVertical: 14, alignItems: 'center', marginTop: 6 },
  primaryText: { color: colors.white, fontSize: 16, fontWeight: '700' },
  disabled: { opacity: 0.7 },
  secondary: { paddingVertical: 10, alignItems: 'center' },
  secondaryText: { color: colors.brand, fontSize: 15, fontWeight: '600' },
});
