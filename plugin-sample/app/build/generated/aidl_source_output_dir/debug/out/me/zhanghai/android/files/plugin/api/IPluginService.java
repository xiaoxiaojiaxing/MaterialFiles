/*
 * This file is auto-generated.  DO NOT MODIFY.
 * Using: C:\\Users\\WINPC\\WorkBuddy\\2026-11-30-19-47-07\\build-tools-install\\android-sdk\\build-tools\\36.0.0\\aidl.exe -pC:\\Users\\WINPC\\WorkBuddy\\2026-11-30-19-47-07\\build-tools-install\\android-sdk\\platforms\\android-36\\framework.aidl -oC:\\Users\\WINPC\\WorkBuddy\\2026-11-30-19-47-07\\MaterialFiles\\plugin-sample\\app\\build\\generated\\aidl_source_output_dir\\debug\\out -IC:\\Users\\WINPC\\WorkBuddy\\2026-11-30-19-47-07\\MaterialFiles\\plugin-sample\\app\\src\\main\\aidl -IC:\\Users\\WINPC\\WorkBuddy\\2026-11-30-19-47-07\\MaterialFiles\\plugin-sample\\app\\src\\debug\\aidl -dC:\\Users\\WINPC\\AppData\\Local\\Temp\\aidl4403168798725487045.d C:\\Users\\WINPC\\WorkBuddy\\2026-11-30-19-47-07\\MaterialFiles\\plugin-sample\\app\\src\\main\\aidl\\me\\zhanghai\\android\\files\\plugin\\api\\IPluginService.aidl
 *
 * DO NOT CHECK THIS FILE INTO A CODE TREE (e.g. git, etc..).
 * ALWAYS GENERATE THIS FILE FROM UPDATED AIDL COMPILER
 * AS A BUILD INTERMEDIATE ONLY. THIS IS NOT SOURCE CODE.
 */
package me.zhanghai.android.files.plugin.api;
public interface IPluginService extends android.os.IInterface
{
  /** Default implementation for IPluginService. */
  public static class Default implements me.zhanghai.android.files.plugin.api.IPluginService
  {
    /**
     * 握手：返回插件实现的契约版本（当前为 1）。
     * 宿主接受范围 [1, PluginContract.API_VERSION]；高于宿主版本时禁用插件。
     */
    @Override public int getApiVersion() throws android.os.RemoteException
    {
      return 0;
    }
    /**
     * 插件能力自述（JSON 字符串，结构见 PluginContract.CAPABILITIES_JSON）。
     * 形如：
     * {"name":"PDF 阅读器","version":"1.0.0","capabilities":["viewer"],
     *  "mimeTypes":["application/pdf"],"actions":[...],"priority":100}
     * 宿主用它构建路由表（mime → 插件、动作 → 插件）。
     */
    @Override public java.lang.String getCapabilities() throws android.os.RemoteException
    {
      return null;
    }
    /**
     * 打开一个文件（插件自行启动其 UI，如阅读器/播放器 Activity）。
     * 
     * @param uri       FileProvider content:// URI（宿主已授予读写权限，插件
     *                  应即时消费，不要持久化 URI——授权仅覆盖本次调用）
     * @param mimeType  文件 MIME 类型（如 application/pdf）
     * @param options   可选参数（Bundle，基础类型；预留键见 PluginContract.OPT_*）
     * @return 0 = 插件已接管；负值 = 拒绝（宿主回退到系统打开）
     */
    @Override public int open(android.net.Uri uri, java.lang.String mimeType, android.os.Bundle options) throws android.os.RemoteException
    {
      return 0;
    }
    /**
     * 执行文件动作（如 extract_apk、classify），异步结果经 callback 回传。
     * 
     * @param action   动作名（必须在 getCapabilities().actions 中声明过）
     * @param uris     目标文件的 FileProvider URI 列表（已授权读写）
     * @param callback 进度/结果/错误回调（可能跨进程，勿在其中做耗时操作）
     * @return 0 = 已受理（异步执行）；负值 = 拒绝（动作不支持/参数错误）
     */
    @Override public int performAction(java.lang.String action, java.util.List<android.net.Uri> uris, me.zhanghai.android.files.plugin.api.IPluginCallback callback) throws android.os.RemoteException
    {
      return 0;
    }
    /**
     * 插件设置页 Activity 的类名（可空字符串表示无设置页）。
     * 宿主用显式 Intent 打开（插件应用上下文），不在宿主进程加载插件代码。
     */
    @Override public java.lang.String getSettingsActivity() throws android.os.RemoteException
    {
      return null;
    }
    @Override
    public android.os.IBinder asBinder() {
      return null;
    }
  }
  /** Local-side IPC implementation stub class. */
  public static abstract class Stub extends android.os.Binder implements me.zhanghai.android.files.plugin.api.IPluginService
  {
    /** Construct the stub and attach it to the interface. */
    @SuppressWarnings("this-escape")
    public Stub()
    {
      this.attachInterface(this, DESCRIPTOR);
    }
    /**
     * Cast an IBinder object into an me.zhanghai.android.files.plugin.api.IPluginService interface,
     * generating a proxy if needed.
     */
    public static me.zhanghai.android.files.plugin.api.IPluginService asInterface(android.os.IBinder obj)
    {
      if ((obj==null)) {
        return null;
      }
      android.os.IInterface iin = obj.queryLocalInterface(DESCRIPTOR);
      if (((iin!=null)&&(iin instanceof me.zhanghai.android.files.plugin.api.IPluginService))) {
        return ((me.zhanghai.android.files.plugin.api.IPluginService)iin);
      }
      return new me.zhanghai.android.files.plugin.api.IPluginService.Stub.Proxy(obj);
    }
    @Override public android.os.IBinder asBinder()
    {
      return this;
    }
    @Override public boolean onTransact(int code, android.os.Parcel data, android.os.Parcel reply, int flags) throws android.os.RemoteException
    {
      java.lang.String descriptor = DESCRIPTOR;
      if (code >= android.os.IBinder.FIRST_CALL_TRANSACTION && code <= android.os.IBinder.LAST_CALL_TRANSACTION) {
        data.enforceInterface(descriptor);
      }
      if (code == INTERFACE_TRANSACTION) {
        reply.writeString(descriptor);
        return true;
      }
      switch (code)
      {
        case TRANSACTION_getApiVersion:
        {
          int _result = this.getApiVersion();
          reply.writeNoException();
          reply.writeInt(_result);
          break;
        }
        case TRANSACTION_getCapabilities:
        {
          java.lang.String _result = this.getCapabilities();
          reply.writeNoException();
          reply.writeString(_result);
          break;
        }
        case TRANSACTION_open:
        {
          android.net.Uri _arg0;
          _arg0 = _Parcel.readTypedObject(data, android.net.Uri.CREATOR);
          java.lang.String _arg1;
          _arg1 = data.readString();
          android.os.Bundle _arg2;
          _arg2 = _Parcel.readTypedObject(data, android.os.Bundle.CREATOR);
          int _result = this.open(_arg0, _arg1, _arg2);
          reply.writeNoException();
          reply.writeInt(_result);
          break;
        }
        case TRANSACTION_performAction:
        {
          java.lang.String _arg0;
          _arg0 = data.readString();
          java.util.List<android.net.Uri> _arg1;
          _arg1 = data.createTypedArrayList(android.net.Uri.CREATOR);
          me.zhanghai.android.files.plugin.api.IPluginCallback _arg2;
          _arg2 = me.zhanghai.android.files.plugin.api.IPluginCallback.Stub.asInterface(data.readStrongBinder());
          int _result = this.performAction(_arg0, _arg1, _arg2);
          reply.writeNoException();
          reply.writeInt(_result);
          break;
        }
        case TRANSACTION_getSettingsActivity:
        {
          java.lang.String _result = this.getSettingsActivity();
          reply.writeNoException();
          reply.writeString(_result);
          break;
        }
        default:
        {
          return super.onTransact(code, data, reply, flags);
        }
      }
      return true;
    }
    private static class Proxy implements me.zhanghai.android.files.plugin.api.IPluginService
    {
      private android.os.IBinder mRemote;
      Proxy(android.os.IBinder remote)
      {
        mRemote = remote;
      }
      @Override public android.os.IBinder asBinder()
      {
        return mRemote;
      }
      public java.lang.String getInterfaceDescriptor()
      {
        return DESCRIPTOR;
      }
      /**
       * 握手：返回插件实现的契约版本（当前为 1）。
       * 宿主接受范围 [1, PluginContract.API_VERSION]；高于宿主版本时禁用插件。
       */
      @Override public int getApiVersion() throws android.os.RemoteException
      {
        android.os.Parcel _data = android.os.Parcel.obtain();
        android.os.Parcel _reply = android.os.Parcel.obtain();
        int _result;
        try {
          _data.writeInterfaceToken(DESCRIPTOR);
          boolean _status = mRemote.transact(Stub.TRANSACTION_getApiVersion, _data, _reply, 0);
          _reply.readException();
          _result = _reply.readInt();
        }
        finally {
          _reply.recycle();
          _data.recycle();
        }
        return _result;
      }
      /**
       * 插件能力自述（JSON 字符串，结构见 PluginContract.CAPABILITIES_JSON）。
       * 形如：
       * {"name":"PDF 阅读器","version":"1.0.0","capabilities":["viewer"],
       *  "mimeTypes":["application/pdf"],"actions":[...],"priority":100}
       * 宿主用它构建路由表（mime → 插件、动作 → 插件）。
       */
      @Override public java.lang.String getCapabilities() throws android.os.RemoteException
      {
        android.os.Parcel _data = android.os.Parcel.obtain();
        android.os.Parcel _reply = android.os.Parcel.obtain();
        java.lang.String _result;
        try {
          _data.writeInterfaceToken(DESCRIPTOR);
          boolean _status = mRemote.transact(Stub.TRANSACTION_getCapabilities, _data, _reply, 0);
          _reply.readException();
          _result = _reply.readString();
        }
        finally {
          _reply.recycle();
          _data.recycle();
        }
        return _result;
      }
      /**
       * 打开一个文件（插件自行启动其 UI，如阅读器/播放器 Activity）。
       * 
       * @param uri       FileProvider content:// URI（宿主已授予读写权限，插件
       *                  应即时消费，不要持久化 URI——授权仅覆盖本次调用）
       * @param mimeType  文件 MIME 类型（如 application/pdf）
       * @param options   可选参数（Bundle，基础类型；预留键见 PluginContract.OPT_*）
       * @return 0 = 插件已接管；负值 = 拒绝（宿主回退到系统打开）
       */
      @Override public int open(android.net.Uri uri, java.lang.String mimeType, android.os.Bundle options) throws android.os.RemoteException
      {
        android.os.Parcel _data = android.os.Parcel.obtain();
        android.os.Parcel _reply = android.os.Parcel.obtain();
        int _result;
        try {
          _data.writeInterfaceToken(DESCRIPTOR);
          _Parcel.writeTypedObject(_data, uri, 0);
          _data.writeString(mimeType);
          _Parcel.writeTypedObject(_data, options, 0);
          boolean _status = mRemote.transact(Stub.TRANSACTION_open, _data, _reply, 0);
          _reply.readException();
          _result = _reply.readInt();
        }
        finally {
          _reply.recycle();
          _data.recycle();
        }
        return _result;
      }
      /**
       * 执行文件动作（如 extract_apk、classify），异步结果经 callback 回传。
       * 
       * @param action   动作名（必须在 getCapabilities().actions 中声明过）
       * @param uris     目标文件的 FileProvider URI 列表（已授权读写）
       * @param callback 进度/结果/错误回调（可能跨进程，勿在其中做耗时操作）
       * @return 0 = 已受理（异步执行）；负值 = 拒绝（动作不支持/参数错误）
       */
      @Override public int performAction(java.lang.String action, java.util.List<android.net.Uri> uris, me.zhanghai.android.files.plugin.api.IPluginCallback callback) throws android.os.RemoteException
      {
        android.os.Parcel _data = android.os.Parcel.obtain();
        android.os.Parcel _reply = android.os.Parcel.obtain();
        int _result;
        try {
          _data.writeInterfaceToken(DESCRIPTOR);
          _data.writeString(action);
          _Parcel.writeTypedList(_data, uris, 0);
          _data.writeStrongInterface(callback);
          boolean _status = mRemote.transact(Stub.TRANSACTION_performAction, _data, _reply, 0);
          _reply.readException();
          _result = _reply.readInt();
        }
        finally {
          _reply.recycle();
          _data.recycle();
        }
        return _result;
      }
      /**
       * 插件设置页 Activity 的类名（可空字符串表示无设置页）。
       * 宿主用显式 Intent 打开（插件应用上下文），不在宿主进程加载插件代码。
       */
      @Override public java.lang.String getSettingsActivity() throws android.os.RemoteException
      {
        android.os.Parcel _data = android.os.Parcel.obtain();
        android.os.Parcel _reply = android.os.Parcel.obtain();
        java.lang.String _result;
        try {
          _data.writeInterfaceToken(DESCRIPTOR);
          boolean _status = mRemote.transact(Stub.TRANSACTION_getSettingsActivity, _data, _reply, 0);
          _reply.readException();
          _result = _reply.readString();
        }
        finally {
          _reply.recycle();
          _data.recycle();
        }
        return _result;
      }
    }
    static final int TRANSACTION_getApiVersion = (android.os.IBinder.FIRST_CALL_TRANSACTION + 0);
    static final int TRANSACTION_getCapabilities = (android.os.IBinder.FIRST_CALL_TRANSACTION + 1);
    static final int TRANSACTION_open = (android.os.IBinder.FIRST_CALL_TRANSACTION + 2);
    static final int TRANSACTION_performAction = (android.os.IBinder.FIRST_CALL_TRANSACTION + 3);
    static final int TRANSACTION_getSettingsActivity = (android.os.IBinder.FIRST_CALL_TRANSACTION + 4);
  }
  /** @hide */
  public static final java.lang.String DESCRIPTOR = "me.zhanghai.android.files.plugin.api.IPluginService";
  /**
   * 握手：返回插件实现的契约版本（当前为 1）。
   * 宿主接受范围 [1, PluginContract.API_VERSION]；高于宿主版本时禁用插件。
   */
  public int getApiVersion() throws android.os.RemoteException;
  /**
   * 插件能力自述（JSON 字符串，结构见 PluginContract.CAPABILITIES_JSON）。
   * 形如：
   * {"name":"PDF 阅读器","version":"1.0.0","capabilities":["viewer"],
   *  "mimeTypes":["application/pdf"],"actions":[...],"priority":100}
   * 宿主用它构建路由表（mime → 插件、动作 → 插件）。
   */
  public java.lang.String getCapabilities() throws android.os.RemoteException;
  /**
   * 打开一个文件（插件自行启动其 UI，如阅读器/播放器 Activity）。
   * 
   * @param uri       FileProvider content:// URI（宿主已授予读写权限，插件
   *                  应即时消费，不要持久化 URI——授权仅覆盖本次调用）
   * @param mimeType  文件 MIME 类型（如 application/pdf）
   * @param options   可选参数（Bundle，基础类型；预留键见 PluginContract.OPT_*）
   * @return 0 = 插件已接管；负值 = 拒绝（宿主回退到系统打开）
   */
  public int open(android.net.Uri uri, java.lang.String mimeType, android.os.Bundle options) throws android.os.RemoteException;
  /**
   * 执行文件动作（如 extract_apk、classify），异步结果经 callback 回传。
   * 
   * @param action   动作名（必须在 getCapabilities().actions 中声明过）
   * @param uris     目标文件的 FileProvider URI 列表（已授权读写）
   * @param callback 进度/结果/错误回调（可能跨进程，勿在其中做耗时操作）
   * @return 0 = 已受理（异步执行）；负值 = 拒绝（动作不支持/参数错误）
   */
  public int performAction(java.lang.String action, java.util.List<android.net.Uri> uris, me.zhanghai.android.files.plugin.api.IPluginCallback callback) throws android.os.RemoteException;
  /**
   * 插件设置页 Activity 的类名（可空字符串表示无设置页）。
   * 宿主用显式 Intent 打开（插件应用上下文），不在宿主进程加载插件代码。
   */
  public java.lang.String getSettingsActivity() throws android.os.RemoteException;
  /** @hide */
  static class _Parcel {
    static private <T> T readTypedObject(
        android.os.Parcel parcel,
        android.os.Parcelable.Creator<T> c) {
      if (parcel.readInt() != 0) {
          return c.createFromParcel(parcel);
      } else {
          return null;
      }
    }
    static private <T extends android.os.Parcelable> void writeTypedObject(
        android.os.Parcel parcel, T value, int parcelableFlags) {
      if (value != null) {
        parcel.writeInt(1);
        value.writeToParcel(parcel, parcelableFlags);
      } else {
        parcel.writeInt(0);
      }
    }
    static private <T extends android.os.Parcelable> void writeTypedList(
        android.os.Parcel parcel, java.util.List<T> value, int parcelableFlags) {
      if (value == null) {
        parcel.writeInt(-1);
      } else {
        int N = value.size();
        int i = 0;
        parcel.writeInt(N);
        while (i < N) {
    writeTypedObject(parcel, value.get(i), parcelableFlags);
          i++;
        }
      }
    }
  }
}
