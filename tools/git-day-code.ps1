<#
.SYNOPSIS
  Kịch bản đẩy code lên GitHub cho nhóm 3 người (Phương, Tài, Ngọc Anh) - dự án AN TÂM.

.DESCRIPTION
  Mỗi người chạy file này trong thư mục dự án. Kịch bản sẽ:
    1. Kiểm tra Git, tài khoản Git (tên, email) và remote origin.
    2. Chuyển sang đúng NHÁNH CỦA BẠN (tạo mới từ develop nếu chưa có).
    3. Chia các file bạn đã sửa thành 4 nhóm: CỦA BẠN / CỦA NGƯỜI KHÁC / DÙNG CHUNG / BỊ CHẶN.
    4. Chỉ đưa vào commit những file CỦA BẠN (file dùng chung chỉ thêm khi bạn đồng ý).
    5. Commit theo mẫu "loại(phạm-vi): nội dung", gộp code mới từ develop (không ghi đè), rồi đẩy lên GitHub.
    6. Mở trang tạo Pull Request (hoặc tạo bằng gh nếu máy có cài GitHub CLI).
  Kịch bản KHÔNG BAO GIỜ dùng --force, KHÔNG commit thẳng lên main/develop, KHÔNG xóa gì của người khác.

.EXAMPLE
  .\tools\git-day-code.ps1                       # mở menu, làm theo hướng dẫn
  .\tools\git-day-code.ps1 -Member Phuong -Task vai -Action Status
  .\tools\git-day-code.ps1 -Member Tai -Task qt -Action Push -Type feat -Message "them loc nhan su theo vai tro"
  .\tools\git-day-code.ps1 -Member NgocAnh -Task vai -Action Push -Type fix -Message "sua check-in" -DryRun   # chạy thử, không thay đổi gì

.PARAMETER Member   Người dùng: Phuong | Tai | NgocAnh
.PARAMETER Task     vai = phần theo vai trò của bạn; qt = phần quản trị viên bạn phụ trách
.PARAMETER Action   Menu | Status | Sync | Push | PR
.PARAMETER Type     feat | fix | ui | refactor | test | docs | chore
.PARAMETER Message  Nội dung commit (ngắn gọn, tiếng Việt không dấu hoặc có dấu đều được)
.PARAMETER DryRun   Chỉ in ra các lệnh sẽ chạy, KHÔNG thay đổi gì
.PARAMETER Yes      Tự trả lời "có" cho các câu xác nhận thông thường (không áp dụng cho file dùng chung)
#>
param(
    [ValidateSet('Phuong', 'Tai', 'NgocAnh')][string]$Member,
    [ValidateSet('vai', 'qt')][string]$Task,
    [ValidateSet('Menu', 'Status', 'Sync', 'Push', 'PR')][string]$Action = 'Menu',
    [ValidateSet('feat', 'fix', 'ui', 'refactor', 'test', 'docs', 'chore')][string]$Type,
    [string]$Message,
    [switch]$DryRun,
    [switch]$Yes
)

$ErrorActionPreference = 'Continue'
try { [Console]::OutputEncoding = [System.Text.Encoding]::UTF8; $OutputEncoding = [System.Text.Encoding]::UTF8 } catch { }

# =====================================================================================================
# 1. CẤU HÌNH NHÓM  (sửa ở đây nếu nhóm đổi phân công; nhớ cập nhật docs/KICH_BAN_GIT.md)
# =====================================================================================================
$J = 'app/src/main/java/com/example/app_thongtinyte'
$L = 'app/src/main/res/layout'
$V = 'app/src/main/res/values'
$T = 'app/src/test/java/com/example/app_thongtinyte'

$Tasks = [ordered]@{
    'Phuong-vai' = @{
        Owner = 'Phương'; Title = 'Bệnh nhân'; Scope = 'benh-nhan'; Branch = 'feature/phuong-benh-nhan'
        Paths = @(
            "$J/feature/patient/", "$J/feature/auth/", "$J/feature/refund/Bn13RefundFragment.kt",
            "$J/data/repository/LichKhamRepository.kt", "$J/data/repository/KhungGioRepository.kt", "$J/data/repository/DichVuRepository.kt",
            "$J/data/repository/HoSoThaiKyRepository.kt", "$J/data/repository/KetQuaBenhNhanRepository.kt", "$J/data/repository/TheoDoiRepository.kt",
            "$J/data/repository/ThanhToanRepository.kt", "$J/data/repository/MocHenRepository.kt", "$J/data/repository/XacThucRepository.kt",
            "$J/data/repository/AuthRepository.kt", "$J/data/repository/ThongBaoRepository.kt",
            "$J/core/notify/", "$J/core/payment/VnPay.kt", "$J/core/ui/SlotPickerView.kt", "$J/core/ui/LineChartView.kt",
            "$L/fragment_bn*.xml", "$L/fragment_login.xml", "$L/sheet_create_profile.xml", "$L/sheet_reschedule.xml", "$L/sheet_appointment_detail.xml",
            "$L/card_next_appt.xml", "$L/card_appt_qr.xml", "$L/card_book_new.xml", "$L/card_call_banner.xml", "$L/card_result_block.xml",
            "$L/card_account.xml", "$L/card_bill.xml", "$L/item_appointment.xml", "$L/item_article.xml", "$L/item_metric_tile.xml",
            "$L/item_metric_bar.xml", "$L/item_milestone.xml", "$L/item_service.xml", "$L/item_shortcut.xml", "$L/view_slot_picker.xml",
            "$L/dialog_cancel.xml", "$V/strings_patient.xml", "$V/strings_epds.xml",
            "$T/BookingIntegrationTest.kt", "$T/Phase2PaymentIntegrationTest.kt", "$T/Phase2ResultsIntegrationTest.kt", "$T/Phase3AuthIntegrationTest.kt",
            "$T/Phase5MocHenTest.kt", "$T/Phase6PatientLogicTest.kt"
        )
    }
    'Phuong-qt' = @{
        Owner = 'Phương'; Title = 'Quản trị: Tổng quan, Hoàn phí, Nhật ký'; Scope = 'quan-tri-tong-quan'; Branch = 'feature/phuong-quan-tri-tong-quan'
        Paths = @(
            "$J/feature/admin/AdminActivity.kt", "$J/feature/admin/AdminCommon.kt", "$J/feature/admin/AdminUi.kt", "$J/feature/admin/AdminSegmentedTabs.kt",
            "$J/feature/admin/Qtv02OverviewFragment.kt", "$J/feature/admin/Qtv02RevenueFragment.kt", "$J/feature/admin/Qtv13AuditFragment.kt",
            "$J/feature/refund/Qtv09RefundFragment.kt", "$J/feature/refund/RefundCommon.kt", "$J/data/repository/HoanPhiRepository.kt",
            "$J/core/ui/WeeklyBarChartView.kt",
            "$L/fragment_admin_overview.xml", "$L/fragment_admin_segmented.xml", "$L/fragment_qtv02_overview.xml", "$L/card_weekly_chart.xml", "$L/card_week_summary.xml",
            "$L/item_kpi_tile.xml", "$L/item_alert_row.xml", "$L/view_alert_head.xml", "$L/item_move_row.xml", "$L/item_tile_stat.xml", "$L/view_admin_header.xml",
            "$V/strings_admin_tongquan.xml", "$T/Phase3RefundIntegrationTest.kt"
        )
    }
    'Tai-vai' = @{
        Owner = 'Tài'; Title = 'Bác sĩ'; Scope = 'bac-si'; Branch = 'feature/tai-bac-si'
        Paths = @(
            "$J/feature/doctor/",
            "$J/data/repository/BenhAnRepository.kt", "$J/data/repository/ChiSoRepository.kt", "$J/data/repository/DonThuocRepository.kt",
            "$J/data/repository/HoSoBacSiRepository.kt", "$J/data/repository/KhamBenhRepository.kt", "$J/data/repository/CongViecRepository.kt",
            "$J/core/util/MetricText.kt",
            "$L/fragment_bs*.xml", "$L/sheet_add_medicine.xml", "$L/sheet_add_metric.xml", "$L/sheet_confirm_gestation.xml", "$L/sheet_task.xml",
            "$V/strings_doctor.xml", "$V/strings_phase1.xml", "$V/strings_phase1b.xml",
            "$T/DoctorFlowIntegrationTest.kt", "$T/Phase1CompletionIntegrationTest.kt", "$T/Phase7MetricTest.kt"
        )
    }
    'Tai-qt' = @{
        Owner = 'Tài'; Title = 'Quản trị: Nhân sự, Phân công, Cài đặt hệ thống'; Scope = 'quan-tri-nhan-su'; Branch = 'feature/tai-quan-tri-nhan-su'
        Paths = @(
            "$J/feature/admin/Qtv04StaffFragment.kt", "$J/feature/admin/Qtv08AssignFragment.kt", "$J/feature/admin/Qtv12RulesFragment.kt",
            "$J/data/repository/TaiKhoanRepository.kt", "$J/data/repository/CauHinhRepository.kt",
            "$L/fragment_qtv04_staff.xml", "$L/fragment_qtv03_manage.xml", "$L/item_staff_card.xml", "$L/card_dispatch.xml",
            "$V/strings_admin_nhansu.xml", "$T/Phase3AdminIntegrationTest.kt"
        )
    }
    'NgocAnh-vai' = @{
        Owner = 'Ngọc Anh'; Title = 'Lễ tân'; Scope = 'le-tan'; Branch = 'feature/ngocanh-le-tan'
        Paths = @(
            "$J/feature/reception/", "$J/feature/refund/Lt10RefundFragment.kt",
            "$J/data/repository/TiepNhanRepository.kt", "$J/data/repository/TiepNhanQuayRepository.kt", "$J/data/repository/LienHeRepository.kt",
            "$J/data/repository/YeuCauRepository.kt",
            "$L/fragment_lt*.xml", "$L/sheet_walkin.xml", "$L/sheet_new_ticket.xml", "$L/view_scan_inline.xml",
            "$V/strings_reception.xml", "$T/CheckInIntegrationTest.kt", "$T/Phase2RequestsIntegrationTest.kt"
        )
    }
    'NgocAnh-qt' = @{
        Owner = 'Ngọc Anh'; Title = 'Quản trị: Lịch làm việc, Dịch vụ, Thuốc, Mẫu phản hồi'; Scope = 'quan-tri-lich-dich-vu'; Branch = 'feature/ngocanh-quan-tri-lich-dich-vu'
        Paths = @(
            "$J/feature/admin/Qtv05ServicesFragment.kt", "$J/feature/admin/Qtv06ScheduleFragment.kt", "$J/feature/admin/Qtv07ShiftFragment.kt",
            "$J/feature/admin/Qtv10TemplatesFragment.kt", "$J/feature/admin/Qtv11CatalogFragment.kt",
            "$J/data/repository/LichLamViecRepository.kt", "$J/data/repository/MauPhanHoiRepository.kt",
            "$V/strings_admin_lichdichvu.xml"
        )
    }
}

# File DÙNG CHUNG: ai sửa cũng ảnh hưởng người khác -> chỉ đưa vào commit khi bạn xác nhận, và nên làm PR riêng, nhỏ.
$Shared = @(
    "$J/core/", "$J/data/model/", "$J/data/repository/QuanTriRepository.kt", "$J/data/repository/NhatKyRepository.kt", "$J/LauncherActivity.kt",
    'app/src/main/AndroidManifest.xml', 'app/build.gradle.kts', 'build.gradle.kts', 'settings.gradle.kts', 'gradle/', 'gradle.properties',
    "$V/strings.xml", "$V/strings_moc.xml", "$V/strings_requests.xml", "$V/strings_phase2.xml", "$V/colors.xml", "$V/themes.xml", "$V/dimens.xml",
    'app/src/main/res/drawable*', 'app/src/main/res/font/', 'app/src/main/res/color/', 'app/src/main/res/xml/', 'app/src/main/res/mipmap*',
    "$L/activity_role.xml", "$L/card_list.xml", "$L/btn_outline.xml", "$L/btn_logout.xml", "$L/chip_filter.xml", "$L/fragment_doctor_page.xml",
    "$L/fragment_tab_page.xml", "$L/fragment_placeholder.xml", "$L/item_*.xml", "$L/sheet_base.xml", "$L/view_*.xml",
    "$T/UtilTest.kt", "$T/DbIntegrationTest.kt", "$T/TestSupport.kt", "$T/Phase4EndToEndTest.kt", "$T/ExampleUnitTest.kt",
    'database/', 'docs/', 'tools/', 'KE_HOACH.md', 'README.md', '.gitignore'
)

# File KHÔNG BAO GIỜ được đưa lên (rác máy, bí mật, kết quả build).
$Forbidden = @(
    'local.properties', '*.apk', '*.aab', '*.keystore', '*.jks', '*.pem', '*.p12', '.env', '*.env', '*.log',
    '.gradle/*', 'build/*', 'app/build/*', '.idea/workspace.xml', '.idea/caches/*', '.idea/libraries/*', '*.iml', '.DS_Store', 'Thumbs.db', '*.hprof'
)

# =====================================================================================================
# 2. HÀM TIỆN ÍCH
# =====================================================================================================
function Say   { param([string]$Text, [string]$Color = 'White') Write-Host $Text -ForegroundColor $Color }
function Ok    { param([string]$Text) Say "[OK]  $Text" 'Green' }
function Warn  { param([string]$Text) Say "[!]   $Text" 'Yellow' }
function Fail  { param([string]$Text) Say "[LOI] $Text" 'Red' }
function Title { param([string]$Text) Say ''; Say ('=' * 78) 'Cyan'; Say "  $Text" 'Cyan'; Say ('=' * 78) 'Cyan' }

$script:LogFile = $null

function Log { param([string]$Text) if ($script:LogFile) { try { Add-Content -Path $script:LogFile -Value ("{0}  {1}" -f (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'), $Text) -Encoding UTF8 } catch { } } }

<# Chạy một lệnh git. -Mutating: lệnh làm thay đổi kho -> ở chế độ -DryRun chỉ in ra, không chạy. Trả về @{Code; Out}. #>
function Run-Git {
    param([string[]]$GitArgs, [switch]$Mutating, [switch]$Quiet)
    $line = 'git ' + ($GitArgs -join ' ')
    if ($Mutating -and $DryRun) { Say "  [CHAY THU] $line" 'DarkYellow'; Log "DRY $line"; return @{ Code = 0; Out = @() } }
    if (-not $Quiet) { Say "  > $line" 'DarkGray' }
    $out = & git -c core.quotepath=false @GitArgs 2>&1 | ForEach-Object { "$_" }
    $code = $LASTEXITCODE
    Log "RUN($code) $line"
    return @{ Code = $code; Out = @($out) }
}

function Ask-YesNo {
    param([string]$Question, [bool]$Default = $true, [switch]$Force)
    if ($Yes -and -not $Force) { return $true }
    $hint = if ($Default) { '[C/k]' } else { '[c/K]' }
    while ($true) {
        $a = (Read-Host "$Question $hint  (c = có, k = không)").Trim().ToLower()
        if ($a -eq '') { return $Default }
        if ($a -in @('c', 'co', 'có', 'y', 'yes')) { return $true }
        if ($a -in @('k', 'khong', 'không', 'n', 'no')) { return $false }
    }
}

function Matches-Pattern {
    param([string]$Path, [string]$Pattern)
    $p = $Path.Replace('\', '/')
    if ($Pattern.EndsWith('/')) { return $p.StartsWith($Pattern) }
    if ($Pattern.Contains('*')) { return ($p -like $Pattern) }
    return ($p -eq $Pattern) -or $p.StartsWith($Pattern + '/')
}
function Matches-Any { param([string]$Path, [string[]]$Patterns) foreach ($x in $Patterns) { if (Matches-Pattern $Path $x) { return $true } } return $false }

# =====================================================================================================
# 3. KIỂM TRA MÔI TRƯỜNG
# =====================================================================================================
function Test-Environment {
    Title 'Bước 0 - Kiểm tra máy'
    if (-not (Get-Command git -ErrorAction SilentlyContinue)) {
        Fail 'Máy chưa cài Git. Tải tại https://git-scm.com/download/win rồi chạy lại.'; return $false
    }
    Ok ("Git: " + ((& git --version) -join ' '))

    $root = (& git rev-parse --show-toplevel 2>$null)
    if ($LASTEXITCODE -ne 0 -or -not $root) { Fail 'Thư mục hiện tại chưa phải kho Git. Hãy mở PowerShell trong thư mục dự án (nơi có file KE_HOACH.md).'; return $false }
    Set-Location $root
    Ok "Thư mục dự án: $root"
    $script:LogFile = Join-Path $root '.git/day-code.log'

    $origin = (& git remote get-url origin 2>$null)
    if ($LASTEXITCODE -ne 0 -or -not $origin) { Fail 'Chưa có remote "origin". Chạy: git remote add origin <đường-dẫn-GitHub>'; return $false }
    $script:Origin = $origin
    Ok "GitHub (origin): $origin"

    $name = (& git config user.name); $mail = (& git config user.email)
    if (-not $name -or -not $mail) {
        Warn 'Chưa khai báo tên / email cho Git (dùng để ghi "ai đã commit").'
        if (-not $name) { $name = Read-Host '  Nhập họ tên của bạn (ví dụ: Nguyen Van Tai)'; Run-Git -GitArgs @('config', '--local', 'user.name', $name) -Mutating | Out-Null }
        if (-not $mail) { $mail = Read-Host '  Nhập email GitHub của bạn'; Run-Git -GitArgs @('config', '--local', 'user.email', $mail) -Mutating | Out-Null }
    }
    Ok "Người commit: $name <$mail>"
    return $true
}

# =====================================================================================================
# 4. CHỌN NGƯỜI VÀ PHẦN VIỆC
# =====================================================================================================
function Select-Member {
    if ($Member) { return $Member }
    Say ''
    Say 'Bạn là ai?' 'White'
    Say '  1. Phương   (Bệnh nhân + Quản trị: Tổng quan / Hoàn phí / Nhật ký)'
    Say '  2. Tài      (Bác sĩ    + Quản trị: Nhân sự / Phân công / Cài đặt)'
    Say '  3. Ngọc Anh (Lễ tân    + Quản trị: Lịch làm việc / Dịch vụ / Thuốc / Mẫu)'
    switch ((Read-Host 'Chọn 1-3').Trim()) { '1' { return 'Phuong' } '2' { return 'Tai' } '3' { return 'NgocAnh' } default { Fail 'Lựa chọn không hợp lệ.'; return $null } }
}

function Select-Task {
    param([string]$M)
    $t = $Task
    if (-not $t) {
        Say ''
        Say 'Hôm nay bạn làm phần nào?' 'White'
        Say ("  1. vai - {0}" -f $Tasks["$M-vai"].Title)
        Say ("  2. qt  - {0}" -f $Tasks["$M-qt"].Title)
        switch ((Read-Host 'Chọn 1-2').Trim()) { '1' { $t = 'vai' } '2' { $t = 'qt' } default { Fail 'Lựa chọn không hợp lệ.'; return $null } }
    }
    return "$M-$t"
}

# =====================================================================================================
# 5. NHÁNH
# =====================================================================================================
function Get-BaseBranch {
    $r = Run-Git -GitArgs @('rev-parse', '--verify', '--quiet', 'refs/remotes/origin/develop') -Quiet
    if ($r.Code -eq 0) { return 'develop' }
    return 'main'
}

function Ensure-Branch {
    param($T)
    $target = $T.Branch
    $cur = ((Run-Git -GitArgs @('rev-parse', '--abbrev-ref', 'HEAD') -Quiet).Out | Select-Object -First 1)
    if ($cur -eq $target) { Ok "Đang ở đúng nhánh của bạn: $target"; return $true }

    Warn "Đang ở nhánh '$cur', nhánh của bạn là '$target'."
    $existsLocal = (Run-Git -GitArgs @('rev-parse', '--verify', '--quiet', "refs/heads/$target") -Quiet).Code -eq 0
    $existsRemote = (Run-Git -GitArgs @('rev-parse', '--verify', '--quiet', "refs/remotes/origin/$target") -Quiet).Code -eq 0
    $base = Get-BaseBranch

    if ($existsLocal) { $r = Run-Git -GitArgs @('switch', $target) -Mutating }
    elseif ($existsRemote) { $r = Run-Git -GitArgs @('switch', '-c', $target, '--track', "origin/$target") -Mutating }
    else {
        Say "  Nhánh '$target' chưa có. Tạo mới từ origin/$base ..." 'White'
        $r = Run-Git -GitArgs @('switch', '-c', $target, "origin/$base") -Mutating
    }
    if ($r.Code -ne 0) {
        Fail 'Không chuyển được nhánh (thường do có file đang sửa trùng với nhánh kia). Chi tiết:'
        $r.Out | ForEach-Object { Say "    $_" 'Red' }
        Say '  Cách xử lý: commit phần đang làm (mục 3) hoặc cất tạm bằng: git stash push -u -m "tam"' 'Yellow'
        return $false
    }
    Ok "Đã chuyển sang nhánh $target"
    return $true
}

# =====================================================================================================
# 6. PHÂN LOẠI FILE THAY ĐỔI
# =====================================================================================================
function Get-Changes {
    $r = Run-Git -GitArgs @('status', '--porcelain=v1', '-uall') -Quiet
    $items = @()
    foreach ($line in $r.Out) {
        if ($line.Length -lt 4) { continue }
        $st = $line.Substring(0, 2); $path = $line.Substring(3).Trim()
        if ($path -match ' -> ') { $path = ($path -split ' -> ')[-1] }
        $path = $path.Trim('"')
        $items += [pscustomobject]@{ Status = $st; Path = $path.Replace('\', '/') }
    }
    return $items
}

function Classify-Changes {
    param($Changes, [string]$MyKey)
    $mine = $Tasks[$MyKey]
    $res = [ordered]@{ Own = @(); Others = @(); Shared = @(); Blocked = @(); Unknown = @() }
    foreach ($c in $Changes) {
        $p = $c.Path
        if (Matches-Any $p $Forbidden) { $res.Blocked += $c; continue }
        if (Matches-Any $p $mine.Paths) { $res.Own += $c; continue }
        $owner = $null
        foreach ($k in $Tasks.Keys) { if ($k -ne $MyKey -and (Matches-Any $p $Tasks[$k].Paths)) { $owner = "$($Tasks[$k].Owner) - $($Tasks[$k].Title)"; break } }
        if ($owner) { $res.Others += [pscustomobject]@{ Status = $c.Status; Path = $p; Owner = $owner }; continue }
        if (Matches-Any $p $Shared) { $res.Shared += $c; continue }
        $res.Unknown += $c
    }
    return $res
}

function Show-Classification {
    param($K)
    function Block { param([string]$Head, $List, [string]$Color, [switch]$ShowOwner)
        if ($List.Count -eq 0) { return }
        Say ''; Say "$Head ($($List.Count))" $Color
        $List | Select-Object -First 40 | ForEach-Object { if ($ShowOwner) { Say ("   {0} {1}   <- {2}" -f $_.Status, $_.Path, $_.Owner) $Color } else { Say ("   {0} {1}" -f $_.Status, $_.Path) $Color } }
        if ($List.Count -gt 40) { Say "   ... và $($List.Count - 40) file nữa" $Color }
    }
    Block 'CỦA BẠN - sẽ được đưa vào commit' $K.Own 'Green'
    Block 'DÙNG CHUNG - cả nhóm cùng dùng, chỉ đưa vào khi bạn xác nhận' $K.Shared 'Yellow'
    Block 'CHƯA PHÂN LOẠI - hỏi nhóm trước khi đưa lên' $K.Unknown 'Yellow'
    Block 'CỦA NGƯỜI KHÁC - KHÔNG đưa vào commit của bạn' $K.Others 'Magenta' -ShowOwner
    Block 'BỊ CHẶN - file rác / bí mật / kết quả build, KHÔNG BAO GIỜ đưa lên' $K.Blocked 'Red'
    if (($K.Own.Count + $K.Shared.Count + $K.Unknown.Count + $K.Others.Count + $K.Blocked.Count) -eq 0) { Say ''; Ok 'Không có thay đổi nào chưa commit.' }
}

# =====================================================================================================
# 7. CÁC THAO TÁC
# =====================================================================================================
function Action-Status {
    param([string]$MyKey)
    $T = $Tasks[$MyKey]
    Title ("Trạng thái - {0}: {1}" -f $T.Owner, $T.Title)
    $cur = ((Run-Git -GitArgs @('rev-parse', '--abbrev-ref', 'HEAD') -Quiet).Out | Select-Object -First 1)
    Say "Nhánh hiện tại : $cur"
    Say "Nhánh của bạn  : $($T.Branch)"
    Show-Classification (Classify-Changes (Get-Changes) $MyKey)
    $ahead = (Run-Git -GitArgs @('log', '--oneline', '@{u}..HEAD') -Quiet)
    if ($ahead.Code -eq 0 -and $ahead.Out.Count -gt 0) { Say ''; Warn "Có $($ahead.Out.Count) commit chưa đẩy lên GitHub (dùng mục Push để đẩy)." }
}

function Merge-Conflict-Help {
    $c = (Run-Git -GitArgs @('diff', '--name-only', '--diff-filter=U') -Quiet).Out
    Fail 'Gộp code bị XUNG ĐỘT ở các file sau (hai người cùng sửa một chỗ):'
    $c | ForEach-Object { Say "    $_" 'Red' }
    Say ''
    Say '  Cách xử lý (xem chi tiết mục 8 trong docs/KICH_BAN_GIT.md):' 'Yellow'
    Say '   1. Mở từng file trên trong Android Studio, tìm các dấu <<<<<<< ======= >>>>>>>, giữ lại đoạn đúng rồi xóa các dấu đó.'
    Say '   2. Chạy: git add <file đã sửa>   rồi   git commit --no-edit'
    Say '   3. Chạy lại kịch bản này (mục Push).'
    Say '   Muốn bỏ cuộc gộp để về như cũ: git merge --abort' 'Yellow'
}

function Do-Merge {
    param([string]$RefName)
    $r = Run-Git -GitArgs @('merge', '--no-edit', $RefName) -Mutating
    if ($r.Code -ne 0) { $r.Out | Select-Object -Last 8 | ForEach-Object { Say "    $_" 'DarkGray' }; Merge-Conflict-Help; return $false }
    return $true
}

function Action-Sync {
    param([string]$MyKey)
    $T = $Tasks[$MyKey]
    Title ("Cập nhật code mới từ nhóm vào nhánh của bạn - {0}" -f $T.Owner)
    if (-not (Ensure-Branch $T)) { return $false }
    $dirty = (Get-Changes).Count -gt 0
    $stashed = $false
    if ($dirty) {
        Warn 'Bạn còn thay đổi chưa commit. Nên commit trước (mục Push) hoặc cất tạm.'
        if (-not (Ask-YesNo 'Cất tạm các thay đổi để gộp code mới, xong trả lại?' $true)) { Say '  Đã hủy. Hãy commit trước rồi chạy lại.' 'Yellow'; return $false }
        $s = Run-Git -GitArgs @('stash', 'push', '-u', '-m', "day-code-tu-dong $(Get-Date -Format 'yyyyMMdd-HHmmss')") -Mutating
        if ($s.Code -ne 0) { Fail 'Không cất tạm được.'; return $false }
        $stashed = $true
    }
    Run-Git -GitArgs @('fetch', 'origin', '--prune') | Out-Null
    $base = Get-BaseBranch
    $behind = (Run-Git -GitArgs @('rev-list', '--count', "HEAD..origin/$base") -Quiet).Out | Select-Object -First 1
    Say "Nhánh origin/$base đang có $behind commit mới mà bạn chưa có."
    $okMerge = $true
    if ([int]$behind -gt 0) { $okMerge = Do-Merge "origin/$base" } else { Ok 'Bạn đã có đủ code mới nhất.' }
    if ($stashed) {
        if ($okMerge) {
            $p = Run-Git -GitArgs @('stash', 'pop') -Mutating
            if ($p.Code -ne 0) { Warn 'Trả lại thay đổi đã cất bị xung đột. Sửa xung đột rồi git add; dữ liệu cất vẫn còn trong "git stash list".' }
        } else { Warn 'Thay đổi của bạn vẫn đang được cất. Sau khi xử lý xong xung đột chạy: git stash pop' }
    }
    if ($okMerge) { Ok 'Xong. Nhánh của bạn đã có code mới nhất từ nhóm.' }
    return $okMerge
}

function Get-RepoUrl {
    if ($script:Origin -match 'github\.com[:/](?<o>[^/]+)/(?<r>[^/]+?)(\.git)?$') { return "https://github.com/$($Matches.o)/$($Matches.r)" }
    return $null
}

function Action-PR {
    param([string]$MyKey, [string]$DefaultTitle)
    $T = $Tasks[$MyKey]
    Title "Tạo Pull Request - $($T.Owner): $($T.Title)"
    $base = Get-BaseBranch
    $url = Get-RepoUrl
    if (-not $url) { Warn 'Không đọc được địa chỉ GitHub từ origin.'; return }
    $web = "$url/compare/$base...$($T.Branch)?expand=1"
    $gh = Get-Command gh -ErrorAction SilentlyContinue
    if ($gh) {
        $title = $DefaultTitle; if (-not $title) { $title = "[{0}] {1}" -f $T.Scope, $T.Title }
        $body = "Phần việc: $($T.Title)`nNgười làm: $($T.Owner)`n`nĐã chạy: ./gradlew.bat :app:assembleDebug và :app:testDebugUnitTest.`nKiểm tra trên máy ảo: (ghi các màn đã thử)"
        if ($DryRun) { Say "  [CHAY THU] gh pr create --base $base --head $($T.Branch) --title `"$title`"" 'DarkYellow' }
        else { & gh pr create --base $base --head $T.Branch --title $title --body $body; if ($LASTEXITCODE -eq 0) { Ok 'Đã tạo Pull Request bằng GitHub CLI.'; return } else { Warn 'gh không tạo được, mở trang web để tạo tay.' } }
    }
    Say "Mở trang tạo Pull Request:" 'White'
    Say "  $web" 'Cyan'
    if (-not $DryRun) { try { Start-Process $web } catch { } }
    Say ''
    Say ('Trên trang GitHub: kiểm tra base = {0}, compare = {1} -> điền tiêu đề, mô tả -> bấm "Create pull request" -> nhờ 1 bạn khác xem rồi "Merge".' -f $base, $T.Branch) 'White'
}

function Action-Push {
    param([string]$MyKey)
    $T = $Tasks[$MyKey]
    Title ("Commit và đẩy code - {0}: {1}" -f $T.Owner, $T.Title)

    # --- 1. đúng nhánh
    if (-not (Ensure-Branch $T)) { return }
    $cur = ((Run-Git -GitArgs @('rev-parse', '--abbrev-ref', 'HEAD') -Quiet).Out | Select-Object -First 1)
    if ($cur -in @('main', 'master', 'develop') -and -not $DryRun) { Fail "Từ chối: không commit thẳng lên '$cur'."; return }

    # --- 2. phân loại
    Title 'Bước 1 - Các file bạn đã sửa'
    $K = Classify-Changes (Get-Changes) $MyKey
    Show-Classification $K
    if ($K.Blocked.Count -gt 0) { Warn 'Các file BỊ CHẶN sẽ không được đưa vào commit. Nếu chúng cứ hiện ra, hãy thêm vào .gitignore (xem mục 10 trong docs/KICH_BAN_GIT.md).' }

    $toAdd = @($K.Own | ForEach-Object { $_.Path })
    if ($K.Shared.Count -gt 0 -or $K.Unknown.Count -gt 0) {
        Say ''
        Warn 'Có file DÙNG CHUNG / CHƯA PHÂN LOẠI. Quy tắc nhóm: chỉ đưa lên khi chính bạn vừa sửa chúng và đã báo nhóm.'
        if (Ask-YesNo 'Đưa cả các file dùng chung / chưa phân loại ở trên vào commit này?' $false -Force) { $toAdd += @($K.Shared | ForEach-Object { $_.Path }); $toAdd += @($K.Unknown | ForEach-Object { $_.Path }) }
    }

    $madeCommit = $false
    if ($toAdd.Count -eq 0) {
        Say ''; Warn 'Không có file nào để commit.'
        $ahead = Run-Git -GitArgs @('log', '--oneline', "origin/$($T.Branch)..HEAD") -Quiet
        if ($ahead.Code -ne 0 -or $ahead.Out.Count -eq 0) { Say '  Không có gì để đẩy. Kết thúc.' 'Yellow'; return }
        Say "  Nhưng có $($ahead.Out.Count) commit cũ chưa đẩy lên GitHub." 'White'
    } else {
        # --- 3. nội dung commit
        Title 'Bước 2 - Nội dung commit'
        $ty = $Type
        if (-not $ty) {
            Say '  Loại thay đổi:  feat = thêm chức năng | fix = sửa lỗi | ui = chỉnh giao diện | refactor = sắp xếp lại mã | test = thêm/sửa test | docs = tài liệu | chore = việc vặt'
            $ty = (Read-Host '  Nhập loại (mặc định feat)').Trim().ToLower(); if (-not $ty) { $ty = 'feat' }
            if ($ty -notin @('feat', 'fix', 'ui', 'refactor', 'test', 'docs', 'chore')) { Fail 'Loại không hợp lệ.'; return }
        }
        $msg = $Message
        if (-not $msg) { $msg = (Read-Host '  Mô tả ngắn việc bạn đã làm (ví dụ: them nut doi lich o man lich kham)').Trim() }
        if ($msg.Length -lt 8) { Fail 'Mô tả quá ngắn (tối thiểu 8 ký tự) - hãy viết rõ bạn đã làm gì.'; return }
        $subject = "{0}({1}): {2}" -f $ty, $T.Scope, $msg
        Say ''; Say "  Dòng commit sẽ là:  $subject" 'Cyan'
        Say ("  Số file: {0}" -f $toAdd.Count) 'White'
        if (-not (Ask-YesNo 'Xác nhận commit?' $true)) { Say '  Đã hủy.' 'Yellow'; return }

        # --- 4. add + commit (chỉ đúng file đã chọn)
        Title 'Bước 3 - Commit'
        Run-Git -GitArgs @('reset', '-q') -Mutating | Out-Null          # bỏ các file đã lỡ add trước đó (không mất code)
        $chunk = 60
        for ($i = 0; $i -lt $toAdd.Count; $i += $chunk) {
            $part = $toAdd[$i..([Math]::Min($i + $chunk, $toAdd.Count) - 1)]
            $a = Run-Git -GitArgs (@('add', '-A', '--') + $part) -Mutating -Quiet
            if ($a.Code -ne 0) { Fail 'git add bị lỗi:'; $a.Out | ForEach-Object { Say "    $_" 'Red' }; return }
        }
        Ok "Đã chọn $($toAdd.Count) file."
        $c = Run-Git -GitArgs @('commit', '-m', $subject) -Mutating
        if ($c.Code -ne 0) { Fail 'git commit bị lỗi:'; $c.Out | ForEach-Object { Say "    $_" 'Red' }; return }
        $madeCommit = $true
        Ok 'Đã commit.'
    }

    # --- 5. lấy code mới của chính nhánh mình (nếu bạn làm ở máy khác) rồi cảnh báo nếu tụt so với develop
    Title 'Bước 4 - Đồng bộ trước khi đẩy'
    Run-Git -GitArgs @('fetch', 'origin', '--prune') | Out-Null
    $hasRemote = (Run-Git -GitArgs @('rev-parse', '--verify', '--quiet', "refs/remotes/origin/$($T.Branch)") -Quiet).Code -eq 0
    if ($hasRemote) {
        $behindSelf = [int]((Run-Git -GitArgs @('rev-list', '--count', "HEAD..origin/$($T.Branch)") -Quiet).Out | Select-Object -First 1)
        if ($behindSelf -gt 0) {
            Say "  Nhánh của bạn trên GitHub có $behindSelf commit mà máy này chưa có -> gộp về."
            if (-not (Do-Merge "origin/$($T.Branch)")) { return }
        } else { Ok 'Nhánh của bạn trên GitHub không có gì mới hơn máy này.' }
    }
    $base = Get-BaseBranch
    $behindBase = [int]((Run-Git -GitArgs @('rev-list', '--count', "HEAD..origin/$base") -Quiet).Out | Select-Object -First 1)
    if ($behindBase -gt 0) {
        Warn "origin/$base có $behindBase commit mới mà nhánh bạn chưa có."
        if (Ask-YesNo "Gộp origin/$base vào nhánh của bạn trước khi đẩy (khuyến nghị)?" $true) { if (-not (Do-Merge "origin/$base")) { return } }
    } else { Ok "Nhánh của bạn đã cập nhật với origin/$base." }

    # --- 6. kiểm tra biên dịch (tùy chọn) rồi đẩy
    if (Test-Path './gradlew.bat') {
        if (Ask-YesNo 'Biên dịch thử (gradlew :app:assembleDebug) trước khi đẩy để chắc chắn không làm hỏng bản chạy? (mất vài phút)' $false) {
            if ($DryRun) { Say '  [CHAY THU] ./gradlew.bat :app:assembleDebug -q' 'DarkYellow' }
            else {
                & ./gradlew.bat ':app:assembleDebug' -q
                if ($LASTEXITCODE -ne 0) { Fail 'Biên dịch lỗi. Sửa lỗi rồi chạy lại - KHÔNG nên đẩy mã đang lỗi lên nhánh chung.'; if (-not (Ask-YesNo 'Vẫn đẩy lên nhánh riêng của bạn?' $false -Force)) { return } } else { Ok 'Biên dịch thành công.' }
            }
        }
    }

    Title 'Bước 5 - Đẩy lên GitHub'
    $p = Run-Git -GitArgs @('push', '-u', 'origin', $T.Branch) -Mutating
    if ($p.Code -ne 0) {
        $p.Out | ForEach-Object { Say "    $_" 'Red' }
        Fail 'Đẩy bị từ chối. Thường do: (1) chưa đăng nhập GitHub / chưa được mời làm cộng tác viên, (2) nhánh trên GitHub có commit mới hơn. Xem mục 11 trong docs/KICH_BAN_GIT.md.'
        return
    }
    Ok "Đã đẩy lên GitHub: origin/$($T.Branch)"
    $url = Get-RepoUrl; if ($url) { Say "  Xem nhánh: $url/tree/$($T.Branch)" 'Cyan' }

    if (Ask-YesNo 'Tạo Pull Request ngay để đưa phần của bạn vào nhánh chung?' $false) { Action-PR $MyKey $null }
    else { Say '  Khi xong việc hãy chạy lại với Action = PR để gửi Pull Request.' 'White' }
}

# =====================================================================================================
# 8. CHƯƠNG TRÌNH CHÍNH
# =====================================================================================================
if ($DryRun) { Say '*** CHẾ ĐỘ CHẠY THỬ: chỉ in lệnh, không thay đổi gì ***' 'DarkYellow' }
if (-not (Test-Environment)) { exit 1 }

$m = Select-Member
if (-not $m) { exit 1 }
$key = Select-Task $m
if (-not $key) { exit 1 }
$info = $Tasks[$key]
Say ''
Say ("Xin chào {0}! Phần việc: {1}  |  Nhánh: {2}" -f $info.Owner, $info.Title, $info.Branch) 'Green'

if ($Action -ne 'Menu') {
    switch ($Action) {
        'Status' { Action-Status $key }
        'Sync'   { Action-Sync $key | Out-Null }
        'Push'   { Action-Push $key }
        'PR'     { Action-PR $key $Message }
    }
    exit 0
}

while ($true) {
    Say ''
    Say '------ MENU ------' 'Cyan'
    Say ' 1. Xem trạng thái (file nào của tôi, file nào của người khác)'
    Say ' 2. Lấy code mới của nhóm về nhánh của tôi (làm đầu mỗi buổi)'
    Say ' 3. Commit và đẩy code của tôi lên GitHub'
    Say ' 4. Tạo Pull Request (khi xong một phần việc)'
    Say ' 0. Thoát'
    switch ((Read-Host 'Chọn').Trim()) {
        '1' { Action-Status $key }
        '2' { Action-Sync $key | Out-Null }
        '3' { Action-Push $key }
        '4' { Action-PR $key $null }
        '0' { Say 'Tạm biệt!' 'Green'; exit 0 }
        default { Warn 'Chọn 0-4.' }
    }
}
