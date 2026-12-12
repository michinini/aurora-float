package com.local.oneedge;

import android.os.IBinder;
import android.os.Parcel;
import android.view.MotionEvent;
import android.view.Surface;

public final class AgentProtocol {
    public static final String DESCRIPTOR = "com.local.oneedge.IDisplayAgent";
    public static final String PONG       = "AURORA_SHELL_OK";

    public static final int TX_PING           = IBinder.FIRST_CALL_TRANSACTION + 0;
    public static final int TX_CREATE_DISPLAY = IBinder.FIRST_CALL_TRANSACTION + 1;
    public static final int TX_RESIZE_DISPLAY = IBinder.FIRST_CALL_TRANSACTION + 2;
    public static final int TX_SET_SURFACE    = IBinder.FIRST_CALL_TRANSACTION + 3;
    public static final int TX_LAUNCH_APP     = IBinder.FIRST_CALL_TRANSACTION + 4;
    public static final int TX_INJECT_MOTION  = IBinder.FIRST_CALL_TRANSACTION + 5;
    public static final int TX_INJECT_KEY     = IBinder.FIRST_CALL_TRANSACTION + 6;
    public static final int TX_MOVE_TO_MAIN   = IBinder.FIRST_CALL_TRANSACTION + 7;
    public static final int TX_RELEASE_DISP   = IBinder.FIRST_CALL_TRANSACTION + 8;
    public static final int TX_DESTROY_ALL    = IBinder.FIRST_CALL_TRANSACTION + 9;
    public static final int TX_HAS_LIVE_TASK  = IBinder.FIRST_CALL_TRANSACTION + 10;

    // Shizuku UserService teardown code
    public static final int TX_SHIZUKU_DESTROY = 16777114;

    public static final class Client {
        private final IBinder remote;

        public Client(IBinder remote) {
            this.remote = remote;
        }

        public boolean isAlive() {
            return remote != null && remote.isBinderAlive();
        }

        public String ping() {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                if (!remote.transact(TX_PING, data, reply, 0)) return null;
                reply.readException();
                return reply.readString();
            } catch (Throwable t) {
                return null;
            } finally {
                data.recycle();
                reply.recycle();
            }
        }

        public int createDisplay(String pkg, int width, int height, int dpi, int refreshHz, Surface surface) {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeString(pkg);
                data.writeInt(width);
                data.writeInt(height);
                data.writeInt(dpi);
                data.writeInt(refreshHz);
                if (surface != null) {
                    data.writeInt(1);
                    surface.writeToParcel(data, 0);
                } else {
                    data.writeInt(0);
                }
                remote.transact(TX_CREATE_DISPLAY, data, reply, 0);
                reply.readException();
                return reply.readInt();
            } catch (Throwable t) {
                return -1;
            } finally {
                data.recycle();
                reply.recycle();
            }
        }

        public void resizeDisplay(int displayId, int width, int height, int dpi) {
            Parcel data = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeInt(displayId);
                data.writeInt(width);
                data.writeInt(height);
                data.writeInt(dpi);
                remote.transact(TX_RESIZE_DISPLAY, data, null, IBinder.FLAG_ONEWAY);
            } catch (Throwable ignored) {
            } finally {
                data.recycle();
            }
        }

        public void setSurface(int displayId, Surface surface) {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeInt(displayId);
                if (surface != null) {
                    data.writeInt(1);
                    surface.writeToParcel(data, 0);
                } else {
                    data.writeInt(0);
                }
                remote.transact(TX_SET_SURFACE, data, reply, 0);
                reply.readException();
            } catch (Throwable ignored) {
            } finally {
                data.recycle();
                reply.recycle();
            }
        }

        public void launchApp(int displayId, String pkg, String activity) {
            Parcel data = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeInt(displayId);
                data.writeString(pkg);
                data.writeString(activity);
                remote.transact(TX_LAUNCH_APP, data, null, IBinder.FLAG_ONEWAY);
            } catch (Throwable ignored) {
            } finally {
                data.recycle();
            }
        }

        /** Ordered async injection so multi-touch stays smooth without blocking the overlay thread. */
        public void injectMotion(int displayId, MotionEvent event) {
            Parcel data = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeInt(displayId);
                event.writeToParcel(data, 0);
                remote.transact(TX_INJECT_MOTION, data, null, IBinder.FLAG_ONEWAY);
            } catch (Throwable ignored) {
            } finally {
                data.recycle();
            }
        }

        public void injectKey(int displayId, int keyCode) {
            Parcel data = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeInt(displayId);
                data.writeInt(keyCode);
                remote.transact(TX_INJECT_KEY, data, null, IBinder.FLAG_ONEWAY);
            } catch (Throwable ignored) {
            } finally {
                data.recycle();
            }
        }

        public void moveToMain(int displayId, String pkg, String activity) {
            Parcel data = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeInt(displayId);
                data.writeString(pkg);
                data.writeString(activity);
                remote.transact(TX_MOVE_TO_MAIN, data, null, IBinder.FLAG_ONEWAY);
            } catch (Throwable ignored) {
            } finally {
                data.recycle();
            }
        }

        public void releaseDisplay(int displayId, String pkg, boolean forceStop) {
            Parcel data = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeInt(displayId);
                data.writeString(pkg != null ? pkg : "");
                data.writeInt(forceStop ? 1 : 0);
                remote.transact(TX_RELEASE_DISP, data, null, IBinder.FLAG_ONEWAY);
            } catch (Throwable ignored) {
            } finally {
                data.recycle();
            }
        }

        public void destroyAll(boolean forceStop) {
            Parcel data = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeInt(forceStop ? 1 : 0);
                remote.transact(TX_DESTROY_ALL, data, null, IBinder.FLAG_ONEWAY);
            } catch (Throwable ignored) {
            } finally {
                data.recycle();
            }
        }

        public void shutdownService() {
            Parcel data = Parcel.obtain();
            try {
                remote.transact(TX_SHIZUKU_DESTROY, data, null, IBinder.FLAG_ONEWAY);
            } catch (Throwable ignored) {
            } finally {
                data.recycle();
            }
        }

        /** Returns 1 if a live task is on displayId, 0 if confirmed empty, -1 if unavailable. */
        public int hasLiveTask(int displayId) {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                data.writeInt(displayId);
                if (!remote.transact(TX_HAS_LIVE_TASK, data, reply, 0)) return -1;
                reply.readException();
                return reply.readInt();
            } catch (Throwable t) {
                return -1;
            } finally {
                data.recycle();
                reply.recycle();
            }
        }
    }
}
