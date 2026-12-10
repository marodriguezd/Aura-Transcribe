package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import com.marodriguezd.auratranscribe.AudioRoutingPolicy.Candidate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AudioRoutingPolicyTest {

    private static Candidate candidate(int type, boolean source, int id) {
        return new Candidate(type, source, id);
    }

    private static Candidate sco(boolean source) {
        return candidate(AudioRoutingPolicy.TYPE_BLUETOOTH_SCO, source, 1);
    }

    private static Candidate bleHeadset(boolean source) {
        return candidate(AudioRoutingPolicy.TYPE_BLE_HEADSET, source, 2);
    }

    private static Candidate hearingAid() {
        return candidate(AudioRoutingPolicy.TYPE_HEARING_AID, true, 3);
    }

    private static Candidate bleSpeaker(boolean source) {
        return candidate(AudioRoutingPolicy.TYPE_BLE_SPEAKER, source, 4);
    }

    private static Candidate usbHeadset() {
        return candidate(AudioRoutingPolicy.TYPE_USB_HEADSET, true, 6);
    }

    private static Candidate usbDevice() {
        return candidate(AudioRoutingPolicy.TYPE_USB_DEVICE, true, 7);
    }

    private static Candidate wiredHeadset() {
        return candidate(AudioRoutingPolicy.TYPE_WIRED_HEADSET, true, 8);
    }

    private static Candidate builtinMic() {
        return candidate(AudioRoutingPolicy.TYPE_BUILTIN_MIC, true, 9);
    }

    private static Candidate select(List<Candidate> devices, boolean bt, boolean wired) {
        return AudioRoutingPolicy.selectInputCandidate(devices, bt, wired);
    }

    @Test
    public void bluetoothInputTypesExcludeTheOutputOnlySpeaker() {
        assertFalse(AudioRoutingPolicy.isBluetoothInputType(AudioRoutingPolicy.TYPE_BLE_SPEAKER));
        assertTrue(AudioRoutingPolicy.isBluetoothInputType(AudioRoutingPolicy.TYPE_BLUETOOTH_SCO));
        assertTrue(AudioRoutingPolicy.isBluetoothInputType(AudioRoutingPolicy.TYPE_BLE_HEADSET));
        assertTrue(AudioRoutingPolicy.isBluetoothInputType(AudioRoutingPolicy.TYPE_HEARING_AID));
    }

    @Test
    public void wiredAndUsbTypesAreClassified() {
        assertTrue(AudioRoutingPolicy.isWiredOrUsbInputType(AudioRoutingPolicy.TYPE_WIRED_HEADSET));
        assertTrue(AudioRoutingPolicy.isWiredOrUsbInputType(AudioRoutingPolicy.TYPE_USB_HEADSET));
        assertTrue(AudioRoutingPolicy.isWiredOrUsbInputType(AudioRoutingPolicy.TYPE_USB_DEVICE));
        assertFalse(AudioRoutingPolicy.isWiredOrUsbInputType(AudioRoutingPolicy.TYPE_BUILTIN_MIC));
        assertFalse(AudioRoutingPolicy.isWiredOrUsbInputType(AudioRoutingPolicy.TYPE_BLE_SPEAKER));
    }

    @Test
    public void bluetoothIsPreferredOverWiredAndUsb() {
        assertEquals(AudioRoutingPolicy.TYPE_BLUETOOTH_SCO,
                select(Arrays.asList(wiredHeadset(), usbHeadset(), sco(true)), true, true).type);
        assertEquals(AudioRoutingPolicy.TYPE_BLE_HEADSET,
                select(Arrays.asList(bleHeadset(true)), true, true).type);
        assertEquals(AudioRoutingPolicy.TYPE_HEARING_AID,
                select(Arrays.asList(hearingAid()), true, true).type);
    }

    @Test
    public void theOutputOnlySpeakerIsNeverACaptureSource() {
        assertNull(select(Arrays.asList(bleSpeaker(false)), true, true));
        assertNull(select(Arrays.asList(bleSpeaker(true)), true, true));
        assertFalse(AudioRoutingPolicy.hasBluetoothInput(Arrays.asList(bleSpeaker(false))));
        assertFalse(AudioRoutingPolicy.hasBluetoothInput(Arrays.asList(bleSpeaker(true))));
    }

    @Test
    public void theOutputOnlySpeakerNeverShadowsARealInput() {
        assertEquals(AudioRoutingPolicy.TYPE_USB_HEADSET,
                select(Arrays.asList(bleSpeaker(false), usbHeadset()), true, true).type);
        assertEquals(AudioRoutingPolicy.TYPE_BLUETOOTH_SCO,
                select(Arrays.asList(bleSpeaker(false), sco(true)), true, true).type);
        assertTrue(AudioRoutingPolicy.hasBluetoothInput(Arrays.asList(bleSpeaker(false), sco(true))));
    }

    @Test
    public void autoModeUsesUsbOrWiredWhenNoBluetoothIsAvailable() {
        assertEquals(AudioRoutingPolicy.TYPE_USB_HEADSET,
                select(Arrays.asList(usbHeadset(), wiredHeadset()), true, true).type);
        assertEquals(AudioRoutingPolicy.TYPE_WIRED_HEADSET,
                select(Arrays.asList(wiredHeadset()), true, true).type);
        assertEquals(AudioRoutingPolicy.TYPE_USB_DEVICE,
                select(Arrays.asList(usbDevice()), true, true).type);
    }

    @Test
    public void bluetoothOnlyModeIgnoresWiredAndUsb() {
        assertNull(select(Arrays.asList(usbHeadset(), wiredHeadset()), true, false));
        assertEquals(AudioRoutingPolicy.TYPE_USB_HEADSET,
                select(Arrays.asList(sco(true), usbHeadset()), false, true).type);
    }

    @Test
    public void aSinkOnlyBluetoothCandidateIsSkipped() {
        assertEquals(AudioRoutingPolicy.TYPE_BLE_HEADSET,
                select(Arrays.asList(sco(false), bleHeadset(true)), true, true).type);
    }

    @Test
    public void theBuiltinMicrophoneIsOnlyAnImplicitFallback() {
        assertNull(select(Arrays.asList(builtinMic()), true, true));
        assertFalse(AudioRoutingPolicy.hasBluetoothInput(Arrays.asList(builtinMic())));
        assertNull(select(Arrays.asList(bleSpeaker(false)), true, true));
    }

    @Test
    public void degenerateDeviceListsAreSafe() {
        assertNull(select(null, true, true));
        assertNull(select(Collections.emptyList(), true, true));
        assertFalse(AudioRoutingPolicy.hasBluetoothInput(null));
        assertFalse(AudioRoutingPolicy.hasBluetoothInput(Collections.emptyList()));
        assertNull(AudioRoutingPolicy.selectCommunicationCandidate(null, true, true));
    }

    @Test
    public void nullEntriesAreIgnoredAndTheFirstMatchWins() {
        List<Candidate> withNulls = new ArrayList<>();
        withNulls.add(null);
        withNulls.add(usbHeadset());
        withNulls.add(null);
        assertEquals(AudioRoutingPolicy.TYPE_USB_HEADSET, select(withNulls, true, true).type);

        Candidate first = candidate(AudioRoutingPolicy.TYPE_BLE_HEADSET, true, 42);
        Candidate second = candidate(AudioRoutingPolicy.TYPE_BLUETOOTH_SCO, true, 43);
        assertEquals(42, select(Arrays.asList(first, second), true, true).id);
    }

    @Test
    public void theBuiltinFallbackIsForbiddenOnlyInBluetoothOnlyMode() {
        assertFalse(AudioRoutingPolicy.builtinFallbackAllowed(
                AudioDeviceManager.MIC_MODE_BLUETOOTH_ONLY));
        assertTrue(AudioRoutingPolicy.builtinFallbackAllowed(AudioDeviceManager.MIC_MODE_AUTO));
        assertTrue(AudioRoutingPolicy.builtinFallbackAllowed(
                AudioDeviceManager.MIC_MODE_BUILTIN_ONLY));
        assertTrue(AudioRoutingPolicy.builtinFallbackAllowed(null));
        assertTrue(AudioRoutingPolicy.builtinFallbackAllowed("unknown_mode"));
    }

    @Test
    public void bluetoothRoutingNeedsACandidateAndAPlatformConfirmation() {
        assertTrue(AudioRoutingPolicy.bluetoothRoutingSucceeded(true, true));
        assertFalse(AudioRoutingPolicy.bluetoothRoutingSucceeded(true, false));
        assertFalse(AudioRoutingPolicy.bluetoothRoutingSucceeded(false, true));
        assertFalse(AudioRoutingPolicy.bluetoothRoutingSucceeded(false, false));
    }

    @Test
    public void communicationDevicesAcceptSinkReportedBluetoothHeadsets() {
        Candidate scoCommunication = sco(false);
        Candidate selected = AudioRoutingPolicy.selectCommunicationCandidate(
                Arrays.asList(bleSpeaker(false), scoCommunication), true, true);
        assertNotNull(selected);
        assertEquals(AudioRoutingPolicy.TYPE_BLUETOOTH_SCO, selected.type);
        assertTrue(AudioRoutingPolicy.hasBluetoothCommunicationDevice(
                Arrays.asList(scoCommunication)));

        Candidate bleCommunication = bleHeadset(false);
        Candidate bleSelected = AudioRoutingPolicy.selectCommunicationCandidate(
                Arrays.asList(bleSpeaker(false), bleCommunication), true, false);
        assertNotNull(bleSelected);
        assertEquals(AudioRoutingPolicy.TYPE_BLE_HEADSET, bleSelected.type);
        assertTrue(AudioRoutingPolicy.hasBluetoothCommunicationDevice(
                Arrays.asList(bleCommunication)));
    }

    @Test
    public void communicationDevicesStillRejectTheOutputOnlySpeaker() {
        List<Candidate> speakers = Arrays.asList(bleSpeaker(false), bleSpeaker(true));
        assertNull(AudioRoutingPolicy.selectCommunicationCandidate(speakers, true, true));
        assertFalse(AudioRoutingPolicy.hasBluetoothCommunicationDevice(speakers));
        assertFalse(AudioRoutingPolicy.hasBluetoothCommunicationDevice(Collections.emptyList()));
    }

    @Test
    public void theHeadsetIconNeedsBluetoothAndAPreferenceThatAllowsIt() {
        assertTrue(AudioRoutingPolicy.showsHeadsetIcon(
                AudioDeviceManager.MIC_MODE_AUTO, true));
        assertTrue(AudioRoutingPolicy.showsHeadsetIcon(
                AudioDeviceManager.MIC_MODE_BLUETOOTH_ONLY, true));
        assertFalse(AudioRoutingPolicy.showsHeadsetIcon(
                AudioDeviceManager.MIC_MODE_AUTO, false));
        assertFalse(AudioRoutingPolicy.showsHeadsetIcon(
                AudioDeviceManager.MIC_MODE_BUILTIN_ONLY, true));
    }
}
