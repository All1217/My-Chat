-- 角色头像：支持前端裁剪压缩后的 data URL（PNG/JPEG/WebP），扩大 avatar_url 存储上限。

ALTER TABLE roleplay_character
    ALTER COLUMN avatar_url TYPE TEXT;

COMMENT ON COLUMN roleplay_character.avatar_url IS '角色头像：data:image/(png|jpeg|webp);base64,... 或 http(s) 图片地址';
