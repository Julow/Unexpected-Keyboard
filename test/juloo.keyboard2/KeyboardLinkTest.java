package juloo.keyboard2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class KeyboardLinkTest
{
  private static final byte[] PAYLOAD = { 0, 1, -1 };
  private static final byte[] FRAME = { 'U', 'K', 'B', 1, 0, 0, 0, 3, 0, 1, -1 };
  private static final byte[] ACK = { 'U', 'K', 'A', 1 };

  @Test public void version_one_and_exact_limit() throws IOException
  {
    ByteArrayOutputStream reply = new ByteArrayOutputStream();
    KeyboardLink.acknowledge(reply);
    assertArrayEquals(ACK, reply.toByteArray());
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    KeyboardLink.send(new ByteArrayInputStream(ACK), out, PAYLOAD);
    assertArrayEquals(FRAME, out.toByteArray());
    assertArrayEquals(PAYLOAD, KeyboardLink.receive(new ByteArrayInputStream(FRAME)));

    byte[] full = new byte[4 * 1024 * 1024];
    out.reset();
    KeyboardLink.send(new ByteArrayInputStream(ACK), out, full);
    assertArrayEquals(full, KeyboardLink.receive(new ByteArrayInputStream(out.toByteArray())));
  }

  @Test public void rejects_incomplete_and_unknown_frames()
  {
    for (int length = 0; length < FRAME.length; length++)
    {
      byte[] short_frame = Arrays.copyOf(FRAME, length);
      assertThrows(EOFException.class,
          () -> KeyboardLink.receive(new ByteArrayInputStream(short_frame)));
    }
    byte[] future = FRAME.clone();
    future[3]++;
    assertThrows(IOException.class, () -> KeyboardLink.receive(new ByteArrayInputStream(future)));
  }

  @Test public void checks_lengths_before_reading_or_sending()
  {
    for (int size : new int[] { -1, 0, KeyboardLink.MAX_BYTES + 1 })
    {
      byte[] frame = ByteBuffer.wrap(FRAME.clone()).putInt(4, size).array();
      IOException error = assertThrows(IOException.class,
          () -> KeyboardLink.receive(new ByteArrayInputStream(frame)));
      assertFalse(error instanceof EOFException);
      if (size >= 0)
      {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThrows(IOException.class,
            () -> KeyboardLink.send(new ByteArrayInputStream(ACK), out, new byte[size]));
        assertEquals(0, out.size());
      }
    }
  }

  @Test public void writing_alone_does_not_confirm_delivery()
  {
    for (byte[] reply : new byte[][] { {}, Arrays.copyOf(ACK, 3), FRAME })
    {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      assertThrows(IOException.class,
          () -> KeyboardLink.send(new ByteArrayInputStream(reply), out, PAYLOAD));
      assertArrayEquals(FRAME, out.toByteArray());
    }
  }
}
