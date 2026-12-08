package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * 已有规范新增色版行（原任务 dev-20261208-135，dev-20261208-137 调整为只进草稿）：
 * 保留原接口，但不再“加一行即发布”；行落到当前草稿，由定版发布统一换版。
 */
@Service
@RequiredArgsConstructor
public class FilmStyleAppendService {
    private final FilmDraftService drafts;

    public Map<String, Object> append(FilmCommands.AppendStyle command, MultipartFile image) {
        return drafts.appendDraftRow(command, image);
    }
}
