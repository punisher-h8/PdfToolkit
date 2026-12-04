package com.wisam.pdftoolkit

import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.LayersClear
import androidx.compose.material.icons.filled.PostAdd
import androidx.compose.material.icons.filled.Collections
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.ui.graphics.vector.ImageVector

/** [accent] is the colour that identifies the category on the home screen. */
enum class Category(@StringRes val label: Int, val accent: Long) {
    ORGANIZE(R.string.cat_organize, 0xFF1E88E5),
    CONVERT(R.string.cat_convert, 0xFF00A082),
    EDIT(R.string.cat_edit, 0xFF8E5CD9),
    OPTIMIZE(R.string.cat_optimize, 0xFFE8710A),
    MORE(R.string.cat_more, 0xFFD81B60),
}

enum class Tool(
    @StringRes val title: Int,
    @StringRes val desc: Int,
    val icon: ImageVector,
    val category: Category,
) {
    ORGANIZE(R.string.tool_organize, R.string.tool_organize_d, Icons.Filled.GridView, Category.ORGANIZE),
    MERGE(R.string.tool_merge, R.string.tool_merge_d, Icons.Filled.MergeType, Category.ORGANIZE),
    SPLIT(R.string.tool_split, R.string.tool_split_d, Icons.Filled.ContentCut, Category.ORGANIZE),
    EXTRACT(R.string.tool_extract, R.string.tool_extract_d, Icons.Filled.ContentCopy, Category.ORGANIZE),
    DELETE(R.string.tool_delete, R.string.tool_delete_d, Icons.Filled.Delete, Category.ORGANIZE),
    ROTATE(R.string.tool_rotate, R.string.tool_rotate_d, Icons.Filled.RotateRight, Category.ORGANIZE),
    CROP(R.string.tool_crop, R.string.tool_crop_d, Icons.Filled.Crop, Category.ORGANIZE),

    NUP(R.string.tool_nup, R.string.tool_nup_d, Icons.Filled.ViewModule, Category.ORGANIZE),
    RESIZE_A4(R.string.tool_a4, R.string.tool_a4_d, Icons.Filled.AspectRatio, Category.ORGANIZE),
    REMOVE_BLANK(R.string.tool_blank, R.string.tool_blank_d, Icons.Filled.LayersClear, Category.ORGANIZE),

    TEXT_TO_PDF(R.string.tool_txt2pdf, R.string.tool_txt2pdf_d, Icons.Filled.PostAdd, Category.CONVERT),
    EXTRACT_IMAGES(R.string.tool_images, R.string.tool_images_d, Icons.Filled.Collections, Category.CONVERT),
    SCAN(R.string.tool_scan, R.string.tool_scan_d, Icons.Filled.CameraAlt, Category.CONVERT),
    IMAGES_TO_PDF(R.string.tool_img2pdf, R.string.tool_img2pdf_d, Icons.Filled.AddPhotoAlternate, Category.CONVERT),
    PDF_TO_IMAGES(R.string.tool_pdf2img, R.string.tool_pdf2img_d, Icons.Filled.Image, Category.CONVERT),
    EXTRACT_TEXT(R.string.tool_text, R.string.tool_text_d, Icons.Filled.TextSnippet, Category.CONVERT),
    OCR(R.string.tool_ocr, R.string.tool_ocr_d, Icons.Filled.FindInPage, Category.CONVERT),
    TO_WORD(R.string.tool_word, R.string.tool_word_d, Icons.Filled.Description, Category.CONVERT),
    TO_EXCEL(R.string.tool_excel, R.string.tool_excel_d, Icons.Filled.TableChart, Category.CONVERT),

    SIGN(R.string.tool_sign, R.string.tool_sign_d, Icons.Filled.Draw, Category.EDIT),
    ANNOTATE(R.string.tool_annotate, R.string.tool_annotate_d, Icons.Filled.Edit, Category.EDIT),
    FORMS(R.string.tool_forms, R.string.tool_forms_d, Icons.Filled.EditNote, Category.EDIT),
    REDACT(R.string.tool_redact, R.string.tool_redact_d, Icons.Filled.VisibilityOff, Category.EDIT),
    WATERMARK(R.string.tool_watermark, R.string.tool_watermark_d, Icons.Filled.WaterDrop, Category.EDIT),
    PAGE_NUMBERS(R.string.tool_numbers, R.string.tool_numbers_d, Icons.Filled.Numbers, Category.EDIT),
    HEADER_FOOTER(R.string.tool_header, R.string.tool_header_d, Icons.Filled.VerticalAlignTop, Category.EDIT),

    COMPRESS(R.string.tool_compress, R.string.tool_compress_d, Icons.Filled.Compress, Category.OPTIMIZE),
    GRAYSCALE(R.string.tool_gray, R.string.tool_gray_d, Icons.Filled.Contrast, Category.OPTIMIZE),
    PROTECT(R.string.tool_protect, R.string.tool_protect_d, Icons.Filled.Lock, Category.OPTIMIZE),
    UNLOCK(R.string.tool_unlock, R.string.tool_unlock_d, Icons.Filled.LockOpen, Category.OPTIMIZE),
    INFO(R.string.tool_info, R.string.tool_info_d, Icons.Filled.Info, Category.OPTIMIZE),
    CLEAN_METADATA(R.string.tool_clean, R.string.tool_clean_d, Icons.Filled.CleaningServices, Category.OPTIMIZE),

    COMPARE(R.string.tool_compare, R.string.tool_compare_d, Icons.Filled.Compare, Category.MORE),
    BATCH(R.string.tool_batch, R.string.tool_batch_d, Icons.Filled.Layers, Category.MORE),
}
