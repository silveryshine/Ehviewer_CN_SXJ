package com.hippo.ehviewer.core.platform;

public interface Storage {

    /** 按平台路径解析；桌面侧为绝对路径，Android 侧由适配器解释。 */
    StorageRef resolve(String path);

    /** 默认下载目录。 */
    StorageRef downloadDir();

    /** UTF-16 units available for a newly generated gallery directory component. */
    default int galleryNameLimit() { return 120; }

    boolean ensureDirectory(StorageRef dir);
}
