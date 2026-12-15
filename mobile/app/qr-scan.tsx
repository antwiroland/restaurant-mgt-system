import { useState } from 'react';
import { View, Text, StyleSheet, Alert, TouchableOpacity } from 'react-native';
import { CameraView, useCameraPermissions } from 'expo-camera';
import { router } from 'expo-router';
import { scanQrToken } from '../src/api/tables';
import { useOfflineStore } from '../src/store/offline';
import { colors } from '../src/theme';

export default function QrScanScreen() {
  const [permission, requestPermission] = useCameraPermissions();
  const [scanned, setScanned] = useState(false);
  const { isOnline } = useOfflineStore();

  if (!permission) return <View />;

  if (!permission.granted) {
    return (
      <View style={styles.center}>
        <Text style={styles.text}>Camera permission required</Text>
        <TouchableOpacity style={styles.btn} onPress={requestPermission}>
          <Text style={styles.btnText}>Grant Permission</Text>
        </TouchableOpacity>
      </View>
    );
  }

  if (!isOnline) {
    return (
      <View style={styles.center}>
        <Text style={styles.text}>QR scan requires internet connection</Text>
        <TouchableOpacity style={styles.btn} onPress={() => router.back()}>
          <Text style={styles.btnText}>Go Back</Text>
        </TouchableOpacity>
      </View>
    );
  }

  function extractToken(scannedData: string): string | null {
    const value = scannedData.trim();
    if (!value) {
      return null;
    }
    if (!value.includes("://")) {
      return value;
    }
    try {
      const url = new URL(value);
      const pathname = url.pathname.toLowerCase();
      if (pathname.startsWith("/scan/")) {
        const pathParts = url.pathname.split("/").filter(Boolean);
        const maybeToken = pathParts.length > 0 ? pathParts[pathParts.length - 1] : null;
        return maybeToken ?? null;
      }
      const tokenQuery = url.searchParams.get("token") ?? url.searchParams.get("tableToken");
      return tokenQuery;
    } catch {
      return null;
    }
  }

  async function handleBarCodeScanned({ data }: { data: string }) {
    if (scanned) return;
    setScanned(true);
    try {
      const token = extractToken(data);
      if (!token) {
        throw new Error("Invalid token");
      }
      const result = await scanQrToken(token);
      // The table opens only after the guest's phone number is checked (against the open session if occupied).
      router.replace({
        pathname: '/table-verify',
        params: {
          token,
          tableId: result.tableId,
          number: result.tableNumber,
          status: result.status,
          occupied: result.requiresVerification ? '1' : '0',
        },
      });
    } catch {
      Alert.alert('Invalid QR', 'This QR code is not valid.', [
        { text: 'Try again', onPress: () => setScanned(false) },
        { text: 'Cancel', onPress: () => router.back() },
      ]);
    }
  }

  return (
    <View style={styles.container}>
      <CameraView
        style={StyleSheet.absoluteFillObject}
        onBarcodeScanned={scanned ? undefined : handleBarCodeScanned}
        barcodeScannerSettings={{ barcodeTypes: ['qr'] }}
      />
      <View style={styles.overlay}>
        <View style={styles.finder} />
        <Text style={styles.hint}>Point camera at table QR code</Text>
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  container: { flex: 1 },
  center: { flex: 1, justifyContent: 'center', alignItems: 'center', padding: 24 },
  text: { fontSize: 16, color: colors.inkSoft, marginBottom: 16, textAlign: 'center' },
  btn: { backgroundColor: colors.brand, borderRadius: 8, paddingHorizontal: 24, paddingVertical: 12 },
  btnText: { color: colors.white, fontWeight: '600' },
  overlay: { ...StyleSheet.absoluteFillObject, justifyContent: 'center', alignItems: 'center' },
  finder: {
    width: 240, height: 240, borderRadius: 12,
    borderWidth: 2, borderColor: colors.white,
  },
  hint: { color: colors.white, marginTop: 16, fontSize: 14, fontWeight: '600' },
});
