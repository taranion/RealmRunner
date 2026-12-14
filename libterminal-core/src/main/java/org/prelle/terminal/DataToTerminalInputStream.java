package org.prelle.terminal;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.System.Logger;
import java.util.List;
import java.util.Objects;

import org.prelle.mudevents.MUDEventProcessor;
import org.prelle.mudevents.PipeEvent;

/**
 * This class helps with the need from the terminal to read from an InputStream,
 * while the same time the application needs to be able to write directly on the terminal.
 * This class provides a ring buffer that can be written to and read from.
 */
public class DataToTerminalInputStream extends InputStream implements MUDEventProcessor {
	
	private final static Logger logger = System.getLogger("terminal");
	
	private static class ReadFromRingBufferOutputStream extends OutputStream {
		private final DataToTerminalInputStream ringBuffer;
		
		public ReadFromRingBufferOutputStream(DataToTerminalInputStream ringBuffer) {
			this.ringBuffer = ringBuffer;
		}
		
		@Override
		public void write(int data) throws IOException {
			ringBuffer.write(data);
		}
		
		@Override
		public void write(byte[] b, int off, int len) throws IOException {
			Objects.checkFromIndexSize(off, len, b.length);
			ringBuffer.writeToTerminal(b, off, len);
		}
		
		@Override
		public void close() throws IOException {
			ringBuffer.close();
		}
	}
	
	private final static int BUFFER_SIZE = 16384;
	
	private final byte[] ringBuffer = new byte[BUFFER_SIZE];
	private int readPos = 0;
	private int available = 0;
	private boolean releaseBuffer = false;
	private boolean closed = false;

	private int writePos = 0;
	private int capacity = BUFFER_SIZE;
	
	private ReadFromRingBufferOutputStream inputStream;

	//-------------------------------------------------------------------
	/**
	 */
	public DataToTerminalInputStream() {
		inputStream = new ReadFromRingBufferOutputStream(this);
	}

	//-------------------------------------------------------------------
	public OutputStream getAsOutputStream() {
		return inputStream;
	}

	//-------------------------------------------------------------------
	public void write(int b) throws IOException {
		logger.log(Logger.Level.TRACE, "ENTER: write: b={0}", b);
		synchronized (ringBuffer) {
			// Wait until there is space in the buffer
			waitForCapacity(1);
			if (closed) {
				throw new IOException("Stream closed");
			}
			if (capacity==0) {
				// Failed to write
				throw new IOException("Buffer overflow: SIZE="+BUFFER_SIZE);
			}
			
			ringBuffer[ writePos ] = (byte) b;
			writePos = (writePos + 1) % BUFFER_SIZE;  // Eventually wrap around
			available++;
			capacity--;
			
			ringBuffer.notifyAll();
		}
//		logger.log(Logger.Level.INFO, "LEAVE: write: b={0}", b);
	}
	
	//-------------------------------------------------------------------
	public void writeToTerminal(byte[] data) {
		if (data == null || data.length == 0) {
			return;
		}
		writeToTerminal(data, 0, data.length);
	}

	//-------------------------------------------------------------------
	public void writeToTerminal(byte[] data, int off, int len) {
		if (data == null || len == 0) {
			return;
		}
		Objects.checkFromIndexSize(off, len, data.length);
		int pos = off;
		int remaining = len;
		synchronized (ringBuffer) {
			while (remaining > 0) {
				while (capacity == 0 && !closed) {
					try {
						ringBuffer.wait();
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
						return;
					}
				}
				if (closed) {
					return;
				}
				int toWrite = Math.min(remaining, capacity);
				int firstPart = Math.min(toWrite, BUFFER_SIZE - writePos);
				System.arraycopy(data, pos, ringBuffer, writePos, firstPart);
				int secondPart = toWrite - firstPart;
				if (secondPart > 0) {
					System.arraycopy(data, pos + firstPart, ringBuffer, 0, secondPart);
				}
				writePos = (writePos + toWrite) % BUFFER_SIZE;
				available += toWrite;
				capacity -= toWrite;
				pos += toWrite;
				remaining -= toWrite;

				ringBuffer.notifyAll();
			}
		}
	}

	//-------------------------------------------------------------------
	private void waitForCapacity(int required) {
		synchronized (ringBuffer) {
			while (capacity < required && !closed) {
				try {
					ringBuffer.wait();
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					return;
				}
			}
		}
	}

	//-------------------------------------------------------------------
	/**
	 * @see java.io.InputStream#read()
	 */
	@Override
	public int read() throws IOException {
//		logger.log(Logger.Level.INFO, "ENTER: read");
		synchronized (ringBuffer) {
			while (available == 0 && !closed) {
				try {
					ringBuffer.wait(100);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					return -1;
				}
			}
			if (available == 0) {
				return -1;
			}
			
			int b = ringBuffer[ readPos ] & 0xFF; // Convert to unsigned
			readPos = (readPos + 1) % BUFFER_SIZE; // Eventually wrap around
			available--;
			capacity++;
			
			ringBuffer.notifyAll();
			logger.log(Logger.Level.TRACE, "LEAVE: read={0} / {1}", b&0xff,(char)b);
			return b;
		}
	}
	
	//-------------------------------------------------------------------
	@Override
	public int read(byte[] buf) throws IOException {
		return read(buf, 0, buf.length);
	}

	//-------------------------------------------------------------------
	@Override
	public int read(byte[] buf, int off, int len) throws IOException {
		Objects.checkFromIndexSize(off, len, buf.length);
		if (len == 0) {
			return 0;
		}
		int readCount = 0;
		try {
			synchronized (ringBuffer) {
				while (available == 0 && !closed) {
					try {
						ringBuffer.wait(100);
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
						return -1;
					}
				}
				if (available == 0) {
					return -1;
				}
				
				readCount = Math.min(available, len);
				int firstPart = Math.min(readCount, BUFFER_SIZE - readPos);
				System.arraycopy(ringBuffer, readPos, buf, off, firstPart);
				int secondPart = readCount - firstPart;
				if (secondPart > 0) {
					System.arraycopy(ringBuffer, 0, buf, off + firstPart, secondPart);
				}
				readPos = (readPos + readCount) % BUFFER_SIZE;
				available -= readCount;
				capacity += readCount;
				
				ringBuffer.notifyAll();
				return readCount;
			}
		} finally {
			logger.log(Logger.Level.TRACE, "LEAVE: read(byte[], int, int) returned {0} bytes", readCount);
		}
	}

	//-------------------------------------------------------------------
	@Override
	public int available() throws IOException {
		synchronized (ringBuffer) {
			return available;
		}
	}

	//-------------------------------------------------------------------
	@Override
	public void close() throws IOException {
		synchronized (ringBuffer) {
			closed = true;
			ringBuffer.notifyAll();
		}
	}

	public void releaseBuffer() {
		releaseBuffer = true;
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.mudevents.MUDEventProcessor#apply(org.prelle.mudevents.MUDEvent)
	 */
	@Override
	public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
		writeToTerminal( event.asRawData() );
		return List.of();
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.mudevents.MUDEventProcessor#getName()
	 */
	@Override
	public String getName() {
		return "ToINS";
	}

	@Override
	public List<PipeEvent> onSendToRemote(PipeEvent event) {
		// TODO Auto-generated method stub
		return null;
	}}
