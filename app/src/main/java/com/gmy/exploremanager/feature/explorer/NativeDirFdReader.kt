package com.gmy.exploremanager.feature.explorer

import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.util.Log
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import java.nio.charset.StandardCharsets

/**
 * 单个目录项的原生枚举结果，对应 Linux/Bionic struct dirent 解析结果。
 */
data class NativeDirEntry(
    val name: String,
    val isDirectory: Boolean,
    val dType: Int
)

/**
 * 通过 JNA 调用系统 libc（dup / close / fdopendir / readdir / closedir + getdents64 兜底），
 * 直接枚举从 SAF openFileDescriptor(dirUri, "r") 取得的目录 fd。
 */
object NativeDirFdReader {
    private const val TAG = "GMY_SAF"
    private const val DT_UNKNOWN = 0
    private const val DT_DIR = 4
    private const val DT_REG = 8
    private const val DT_LNK = 10

    // Android Bionic struct dirent / linux_dirent64 内存布局（32 位与 64 位完全一致）：
    // d_ino (8B, @0) | d_off (8B, @8) | d_reclen (2B, @16) | d_type (1B, @18) | d_name[] (@19)
    private const val OFFSET_D_RECLEN = 16L
    private const val OFFSET_D_TYPE = 18L
    private const val OFFSET_D_NAME = 19L

    private interface LibC : Library {
        fun dup(fd: Int): Int
        fun close(fd: Int): Int
        fun fdopendir(fd: Int): Pointer?
        fun readdir(dirp: Pointer): Pointer?
        fun closedir(dirp: Pointer): Int
        fun syscall(number: NativeLong, fd: Int, dirp: Pointer, count: Int): Int
    }

    private val libc: LibC by lazy {
        Native.load("c", LibC::class.java)
    }

    private fun getDents64SyscallNumber(): Long {
        val abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
        return when {
            abi.startsWith("arm64") -> 61L
            abi.startsWith("x86_64") -> 217L
            abi.startsWith("armeabi") -> 217L
            abi.startsWith("x86") -> 220L
            else -> 61L
        }
    }

    /**
     * 枚举目录 ParcelFileDescriptor 下的所有直接子项（自动跳过 "." 与 ".."）。
     */
    fun listDir(pfd: ParcelFileDescriptor): List<NativeDirEntry> {
        runCatching { Os.lseek(pfd.fileDescriptor, 0L, OsConstants.SEEK_SET) }
        val rawFd = pfd.fd
        val dupFd = libc.dup(rawFd)
        if (dupFd < 0) {
            throw IllegalStateException("libc.dup($rawFd) failed with errno=${Native.getLastError()}")
        }

        val dirPtr = libc.fdopendir(dupFd)
        if (dirPtr != null) {
            val result = mutableListOf<NativeDirEntry>()
            try {
                while (true) {
                    val entryPtr = libc.readdir(dirPtr) ?: break
                    val dType = entryPtr.getByte(OFFSET_D_TYPE).toInt() and 0xFF
                    val name = readUtf8CString(entryPtr, OFFSET_D_NAME)
                    if (name.isEmpty() || name == "." || name == "..") continue
                    result.add(
                        NativeDirEntry(
                            name = name,
                            isDirectory = dType == DT_DIR,
                            dType = dType
                        )
                    )
                }
            } finally {
                val closeRc = libc.closedir(dirPtr)
                if (closeRc != 0) {
                    Log.w(TAG, "libc.closedir failed rc=$closeRc errno=${Native.getLastError()}")
                }
            }
            if (result.isNotEmpty()) return result
            // 若 fdopendir+readdir 返回空，rewind 后再试一次 getdents64
            runCatching { Os.lseek(pfd.fileDescriptor, 0L, OsConstants.SEEK_SET) }
            return listDirViaGetdents64(rawFd)
        } else {
            val err = Native.getLastError()
            libc.close(dupFd)
            return runCatching {
                runCatching { Os.lseek(pfd.fileDescriptor, 0L, OsConstants.SEEK_SET) }
                listDirViaGetdents64(rawFd)
            }.getOrElse {
                throw IllegalStateException("libc.fdopendir($dupFd) failed with errno=$err")
            }
        }
    }

    private fun listDirViaGetdents64(fd: Int): List<NativeDirEntry> {
        val sysNr = NativeLong(getDents64SyscallNumber())
        val bufSize = 32 * 1024
        val buf = Memory(bufSize.toLong())
        val result = mutableListOf<NativeDirEntry>()
        while (true) {
            val nRead = libc.syscall(sysNr, fd, buf, bufSize)
            if (nRead < 0) {
                throw IllegalStateException("syscall(getdents64, $fd) failed errno=${Native.getLastError()}")
            }
            if (nRead == 0) break
            var pos = 0L
            while (pos < nRead.toLong()) {
                val reclen = buf.getShort(pos + OFFSET_D_RECLEN).toInt() and 0xFFFF
                if (reclen <= 0) break
                val dType = buf.getByte(pos + OFFSET_D_TYPE).toInt() and 0xFF
                val name = readUtf8CString(buf, pos + OFFSET_D_NAME)
                if (name.isNotEmpty() && name != "." && name != "..") {
                    result.add(
                        NativeDirEntry(
                            name = name,
                            isDirectory = dType == DT_DIR,
                            dType = dType
                        )
                    )
                }
                pos += reclen.toLong()
            }
        }
        return result
    }

    private fun readUtf8CString(ptr: Pointer, offset: Long): String {
        val bytes = mutableListOf<Byte>()
        var cursor = offset
        while (bytes.size < 4096) {
            val b = ptr.getByte(cursor++)
            if (b == 0.toByte()) break
            bytes.add(b)
        }
        if (bytes.isEmpty()) return ""
        return String(bytes.toByteArray(), StandardCharsets.UTF_8)
    }
}
