package com.hippo.ehviewer.core.platform;

public interface Storage {

    /** 按平台路径解析；桌面侧为绝对路径，Android 侧由适配器解释。 */
    StorageRef resolve(String path);

    /** 默认下载目录。 */
    StorageRef downloadDir();

    /**
     * Resolve a single gallery directory directly under downloadDir(), verifying
     * leaf-name and real-path boundaries on platforms that support links/junctions.
     * Returns null when the name or target directory is invalid or redirected.
     */
    default StorageRef galleryDir(String name, boolean create) {
        StorageRef parent = downloadDir();
        if (create) ensureDirectory(parent);
        return parent.child(name);
    }

    /** UTF-16 units available for a newly generated gallery directory component. */
    default int galleryNameLimit() { return 120; }

    boolean ensureDirectory(StorageRef dir);
}
