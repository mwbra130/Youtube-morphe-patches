package app.morphe.extension.music.patches.jam;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RemoteControlProtocolTest {
    @Test
    public void acceptsOnlyPlaybackAndQueueCommands() {
        for (String op : new String[] {
                "PLAY", "SEEK", "SKIP_NEXT", "SKIP_PREVIOUS",
                "ADD", "PLAY_NEXT", "REMOVE", "MOVE"
        }) {
            assertTrue(op, RemoteControlProtocol.isAllowedCommand(op));
        }
        for (String op : new String[] {"SNAPSHOT", "HELLO", "PAIR", "EXEC", "", null}) {
            assertFalse(String.valueOf(op), RemoteControlProtocol.isAllowedCommand(op));
        }
    }

    @Test
    public void pairingCodeIsSixDecimalDigits() {
        String code = RemoteControlProtocol.newPairingCode();
        assertTrue(RemoteControlProtocol.isPairingCode(code));
        assertFalse(RemoteControlProtocol.isPairingCode("12345"));
        assertFalse(RemoteControlProtocol.isPairingCode("12345x"));
        assertFalse(RemoteControlProtocol.isPairingCode(null));
    }

    @Test
    public void sessionTokensAreUnpredictableAndComparedAsSecrets() {
        String first = RemoteControlProtocol.newToken();
        String second = RemoteControlProtocol.newToken();
        assertNotEquals(first, second);
        assertTrue(RemoteControlProtocol.equalSecret(first, first));
        assertFalse(RemoteControlProtocol.equalSecret(first, second));
        assertFalse(RemoteControlProtocol.equalSecret(first, null));
    }
}
