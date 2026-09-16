# PHÂN TÍCH NGHIỆP VỤ CRM VFL — PHASE 1

**Phiên bản:** 1.0 — Ngày 08/09/2026  
**Mục đích:** Gửi đại diện nghiệp vụ xem xét và duyệt phạm vi tính năng trước khi thiết kế chi tiết, phát triển phần mềm và cơ sở dữ liệu.  
**Trạng thái:** Dự thảo chờ duyệt — chưa phải biên bản chấp thuận.  
**Đơn vị sử dụng đầu tiên:** VFL và các CLB trực thuộc.

## 1. Mục tiêu và cách duyệt tài liệu

CRM hỗ trợ vận hành xuyên suốt từ tiếp nhận khách, chăm sóc, tư vấn, bán dịch vụ, thu tiền, cấp gói, đặt lịch và sử dụng dịch vụ đến tái tục. Hệ thống đồng thời quản lý nhân viên, ca làm, chấm công, thu nhập và lương để CLB đối soát được hoạt động kinh doanh với vận hành thực tế.

Tài liệu này mô tả **người nào làm gì, khi nào được làm, kết quả nhận được và trường hợp cần xử lý ngoại lệ**. Các thiết kế kỹ thuật đã có là tài liệu tham khảo; nếu nghiệp vụ được duyệt khác với thiết kế hiện tại, thiết kế kỹ thuật phải được cập nhật theo quyết định duyệt.

Người duyệt cần xác nhận ba nội dung:

1. **Phạm vi:** Chức năng nào giữ trong Phase 1, điều chỉnh hoặc chuyển sang giai đoạn sau.
2. **Luồng vận hành:** Người thao tác, người duyệt, điều kiện chuyển bước và cách xử lý ngoại lệ có phù hợp thực tế CLB không.
3. **Chính sách:** Các câu hỏi ở mục 9 phải có câu trả lời trước khi triển khai phần chức năng chịu ảnh hưởng.

Các nguyên tắc đã trao đổi với nhóm xây dựng được ghi ở mục 4 để người duyệt có đủ ngữ cảnh. Chúng chưa thay thế chữ ký hoặc xác nhận chính thức của đại diện nghiệp vụ.

## 2. Phạm vi và khái niệm sử dụng

### 2.1. Phạm vi tổ chức

Một doanh nghiệp có thể sở hữu nhiều CLB. VFL là doanh nghiệp sử dụng đầu tiên; sau này hệ thống có thể được cung cấp cho doanh nghiệp khác. Dữ liệu và quyền quản lý của các doanh nghiệp độc lập với nhau. Quản lý toàn VFL không mặc nhiên có quyền xem doanh nghiệp khác.

Trong cùng doanh nghiệp, một người có một hồ sơ khách hàng chung. Việc nhân viên được xem phần nào của hồ sơ phụ thuộc CLB và quyền được cấp, không phải cứ có hồ sơ chung là được xem toàn bộ thông tin.

### 2.2. Thuật ngữ

| Thuật ngữ | Ý nghĩa nghiệp vụ | Ví dụ |
|---|---|---|
| Khách hàng | Một người đã có hồ sơ, có thể chưa mua dịch vụ | Khách để lại số điện thoại để tư vấn |
| Lead / cơ hội bán | Một nhu cầu mua cần theo dõi kết quả | Khách A quan tâm gói Gym; sau đó có cơ hội mua PT riêng |
| Hội viên | Hồ sơ người sử dụng được tạo khi cấp gói có định danh | Khách A được cấp mã hội viên khi nhận gói |
| Gói hội viên | Một gói dịch vụ cụ thể đã cấp, có điều kiện và quyền sử dụng riêng | Gói Gym 12 tháng và gói PT 20 buổi của cùng hội viên |
| Người thanh toán | Người trả tiền, có thể khác người sử dụng | Phụ huynh mua gói bơi cho con |
| Người chăm sóc khách | Người phụ trách chính hồ sơ khách tại một CLB | CS của CLB 1 chăm sóc khách A |
| Người phụ trách cơ hội | Người theo đuổi một cơ hội bán cụ thể | Sale xử lý cơ hội mua PT của khách A |
| Hoạt động chăm sóc | Cuộc gọi, ghi chú hoặc việc cần làm với khách | Gọi lại khách vào ngày mai |
| Hẹn tư vấn | Một cuộc hẹn có giờ bắt đầu/kết thúc và nhân viên phụ trách | Tư vấn tại CLB từ 15:00 đến 15:30 |
| Buổi dịch vụ | Buổi lớp, PT hoặc buổi thử đã lên lịch | Pilates nhóm lúc 18:00 |
| Giảm nghĩa vụ phải thu | Điều chỉnh số tiền khách còn phải thanh toán | Giảm 500.000 đồng do thay đổi dịch vụ |
| Hoàn tiền | Trả lại tiền đã thu | Hoàn 500.000 đồng về khoản thanh toán trước |

### 2.3. Trong và ngoài Phase 1

**Trong phạm vi đề xuất:** 67 chức năng ở mục 5, bao gồm nhân sự, công và lương. Các phần còn thiếu chính sách vẫn nằm trong phạm vi đề xuất nhưng chưa đủ điều kiện khóa yêu cầu chi tiết.

**Chưa bao gồm:** bán thuê bao CRM tự động, cổng tự đăng ký doanh nghiệp, ứng dụng hội viên riêng, hóa đơn điện tử/chữ ký số, tự động chuyển khoản lương, tích hợp máy chấm công/cổng kiểm soát, hệ thống voucher đầy đủ, quản lý kho/thiết bị chuyên sâu và công cụ tự thiết kế quy trình. Cấp mã ra/vào và ghi nhận nghiệp vụ được giữ trong phạm vi; kết nối phần cứng là hạng mục riêng.

## 3. Người dùng và trách nhiệm

| Nhóm người dùng | Công việc chính | Giới hạn cần thống nhất |
|---|---|---|
| Sale | Tiếp nhận nhu cầu, chăm sóc cơ hội, tư vấn, lập đơn, theo dõi tái tục | Không tự có quyền xác nhận tiền hoặc duyệt ưu đãi vượt hạn mức |
| CS / lễ tân | Tra cứu khách, tiếp đón, đặt hẹn, hỗ trợ gói và ra/vào | Gửi yêu cầu thay đổi gói; quyền duyệt phải cấp riêng |
| PT / giáo viên | Xem lịch được phân công, thực hiện buổi, ghi nhận kết quả | Chỉ xem thông tin khách cần cho nhiệm vụ được giao |
| Thu ngân / kế toán | Xác minh thu/hoàn, phân bổ tiền, theo dõi công nợ, đối soát | Không tự thay đổi quyền sử dụng ngoài chính sách được duyệt |
| Quản lý CLB | Phân công, xếp lịch, giải quyết xung đột, duyệt trong thẩm quyền | Phạm vi CLB được giao và hạn mức được phê duyệt |
| HR / người phụ trách lương | Hồ sơ nhân viên, công, phép, thu nhập và bảng lương | Xem/duyệt/chi lương được phân quyền riêng |
| Quản trị doanh nghiệp | Quản lý CLB, tài khoản, quyền và tham số chung | Chỉ trong doanh nghiệp của mình |
| Ban điều hành | Xem chỉ tiêu, báo cáo và kiểm soát hoạt động | Phạm vi CLB/toàn doanh nghiệp theo quyền được cấp |

Một người có thể kiêm nhiều vai trò. Chức danh nghề nghiệp không tự quyết định quyền phần mềm. Quyền xem lương, xuất dữ liệu, xác nhận tiền, duyệt gói và phân công cần được cấp rõ. Danh sách người duyệt và hạn mức cụ thể được chốt tại mục 9.

## 4. Nguyên tắc nghiệp vụ nền tảng

| Mã | Nguyên tắc được đưa vào bản duyệt |
|---|---|
| BR01 | Một người dùng chung hồ sơ trong cùng doanh nghiệp; mua thêm dịch vụ hoặc sang CLB khác không tạo hồ sơ mới. Số điện thoại trùng được cảnh báo, không tự gộp vì có thể là số gia đình. |
| BR02 | Mỗi khách tại mỗi CLB có tối đa một người chăm sóc chính tại một thời điểm. Khi đưa khách vào diện chăm sóc phải phân công rõ; bàn giao giữ được người cũ, người mới và thời điểm hiệu lực. |
| BR03 | Người chăm sóc khách, người phụ trách cơ hội, PT phụ trách gói, người thực dạy và người hưởng doanh số có thể khác nhau. Không tự thay toàn bộ các vai trò khi đổi một người. |
| BR04 | Có thể chăm sóc hoặc đặt hẹn cho khách chưa có cơ hội bán. Một khách có thể có nhiều cơ hội theo nhu cầu khác nhau. |
| BR05 | Cơ hội được ghi nhận bán thành công khi đơn đã xác nhận có khoản thu dương đầu tiên đã xác minh. Gói miễn phí phải được duyệt và áp dụng, có bằng chứng quyết định. Hoàn tiền sau đó không xóa lịch sử bán thành công. |
| BR06 | Cấp hồ sơ hội viên khi cấp gói cho người dùng có định danh; việc được bắt đầu sử dụng gói phụ thuộc điều kiện kích hoạt riêng. Vé vô danh không tạo hội viên giả. |
| BR07 | Trạng thái hồ sơ hội viên và trạng thái từng gói được hiển thị riêng. Có mã hội viên không có nghĩa mọi gói đều được sử dụng. |
| BR08 | Người trả tiền có thể khác người sử dụng. Gói dùng chung phải xác định rõ người được dùng và cách tính lượt. |
| BR09 | Thay đổi gói theo quy trình gửi–duyệt–áp dụng. Được duyệt chưa có nghĩa quyền đã thay đổi. Bảo lưu có quy trình yêu cầu và phê duyệt riêng. |
| BR10 | Lịch rảnh dựa trên ca làm, phép đã duyệt, buổi dạy, tư vấn và khoảng bận. Khi đổi lịch phải xử lý các lịch bị ảnh hưởng trước khi hoàn tất. |
| BR11 | Giờ làm dự kiến khác giờ làm thực tế; lịch học khác chấm công nhân viên; check-in CLB khác điểm danh buổi học. |
| BR12 | Thu, hoàn, giảm nghĩa vụ và nợ phải đối soát được. Giảm nghĩa vụ không tự đồng nghĩa đã hoàn tiền. Gửi thao tác lặp không tạo thêm giao dịch hoặc quyền sử dụng. |
| BR13 | Nhân viên nghỉ việc phải bàn giao nhiệm vụ và lịch tương lai. Lịch sử doanh số, công, buổi dạy và lương được giữ. |
| BR14 | Thay đổi giá/chính sách mới không tự sửa giao dịch cũ. Những sửa sai ảnh hưởng tiền, lượt hoặc lương phải có lý do và người chịu trách nhiệm. |

## 5. Danh mục tính năng đề xuất duyệt

Mã chức năng được giữ để trao đổi và truy vết yêu cầu. Tất cả các dòng dưới đây đang ở trạng thái **đề xuất Phase 1**, chưa mặc nhiên được duyệt. Người duyệt ghi thay đổi bằng mã tương ứng tại mục 10.

### 5.1. Khách hàng và chăm sóc — 9 chức năng

| Mã | Tính năng | Kết quả người dùng nhận được |
|---|---|---|
| CRM01 | Hồ sơ khách hàng thống nhất | Tìm, tạo và cập nhật hồ sơ; xem lịch sử phù hợp quyền; cảnh báo trùng |
| CRM02 | Nguồn và giới thiệu khách | Biết khách/cơ hội đến từ kênh nào, ai giới thiệu |
| CRM03 | Cơ hội bán hàng | Theo dõi giai đoạn, nhu cầu, người phụ trách và lý do không mua |
| CRM04 | Phân công và theo dõi chăm sóc | Giao người xử lý cơ hội; xem việc cần làm, quá hạn và kết quả |
| CRM05 | Liên hệ và lịch hẹn tư vấn | Ghi cuộc gọi/công việc, đặt hẹn có thời lượng, theo dõi đến/hủy/vắng |
| CRM06 | Tiếp nhận khách tham quan | Ghi giờ vào/ra, nhân viên tiếp và kết quả tham quan |
| CRM07 | Theo dõi chuyển đổi mua dịch vụ | Xem từ cơ hội tới đơn, thu tiền và cấp gói; phân biệt bán thành công với kích hoạt |
| CRM08 | Chăm sóc tái tục | Danh sách gói sắp hết hạn và cơ hội/việc theo dõi tái tục không bị tạo trùng |
| CRM09 | Người chăm sóc khách theo CLB | Phân công, bàn giao và tra cứu lịch sử người chăm sóc chính |

### 5.2. Dịch vụ và chính sách bán — 4 chức năng

| Mã | Tính năng | Kết quả người dùng nhận được |
|---|---|---|
| CAT01 | Danh mục dịch vụ/sản phẩm | Quản lý Gym, Pilates, PT, bơi, gói và hàng bán lẻ; ngừng bán vẫn giữ lịch sử |
| CAT02 | Giá và chính sách theo thời điểm | Áp đúng giá, thời hạn và điều kiện đã bán; giữ được chính sách cũ |
| CAT03 | Quyền lợi gói | Xác định dịch vụ, số lượt, giờ sử dụng và cách tính lượt |
| CAT04 | CLB và người được sử dụng | Xác định gói dùng tại đâu, cho ai và có dùng chung hay không |

### 5.3. Bán hàng và hợp đồng — 6 chức năng

| Mã | Tính năng | Kết quả người dùng nhận được |
|---|---|---|
| SAL01 | Lập đơn bán | Chọn dịch vụ, người trả tiền, người dùng và điều kiện bán |
| SAL02 | Bán nhanh tại quầy | Bán vé ngày, vé bơi hoặc hàng lẻ với quy trình rút gọn |
| SAL03 | Giảm giá và tặng quyền lợi | Ghi ưu đãi, lý do và kiểm tra thẩm quyền áp dụng |
| SAL04 | Hợp đồng | Lập, ghi nhận ký, tra cứu và xử lý chấm dứt theo quy trình |
| SAL05 | Phân chia doanh số | Ghi người được hưởng doanh số và tỷ lệ theo nhóm đã thống nhất |
| SAL06 | Chứng từ bán | Xem/in chứng từ nội bộ, hợp đồng và tài liệu liên quan |

### 5.4. Thu tiền và công nợ — 6 chức năng

| Mã | Tính năng | Kết quả người dùng nhận được |
|---|---|---|
| FIN01 | Lịch phải thu | Theo dõi từng đợt thanh toán và ngày đến hạn |
| FIN02 | Ghi nhận, xác minh tiền thu | Phân biệt tiền chờ xác minh và tiền đã xác nhận |
| FIN03 | Phân bổ thanh toán | Biết tiền đã trả cho dịch vụ và đợt nào |
| FIN04 | Công nợ và đối soát | Xem nợ từng đợt/toàn đơn, khoản quá hạn và nguồn phát sinh |
| FIN05 | Giảm nghĩa vụ phải thu | Phát hành điều chỉnh có thẩm quyền, phân đúng phần nghĩa vụ được giảm |
| FIN06 | Hoàn tiền | Trả lại tiền theo khoản thu nguồn, giữ đầy đủ lịch sử và số còn có thể hoàn |

### 5.5. Hội viên và gói — 10 chức năng

| Mã | Tính năng | Kết quả người dùng nhận được |
|---|---|---|
| MEM01 | Hồ sơ hội viên | Quản lý mã và trạng thái hồ sơ, tách khỏi gói đang có |
| MEM02 | Cấp gói và người sử dụng | Cấp đúng gói/quyền lợi cho đúng người, kể cả gói dùng chung |
| MEM03 | Kích hoạt và hiệu lực | Xác định khi nào được sử dụng, vì sao chưa đủ điều kiện |
| MEM04 | Sale/CS và PT phụ trách gói | Biết ai hỗ trợ hoặc phụ trách chuyên môn cho từng gói |
| MEM05 | Bảo lưu | Gửi, duyệt và theo dõi thời gian bảo lưu cùng lịch bị ảnh hưởng |
| MEM06 | Tái tục và cộng hạn | Phân biệt mua chu kỳ mới với kéo dài gói hiện có |
| MEM07 | Nâng cấp và chuyển nhượng | Thay gói/người dùng theo quyết định đã duyệt, giữ lịch sử cũ |
| MEM08 | Hủy gói | Dừng quyền theo quyết định; xử lý tiền và lịch liên quan |
| MEM09 | Sổ lượt sử dụng | Xem lượt có, đã dùng, đang giữ chỗ và điều chỉnh có lý do |
| MEM10 | Yêu cầu thay đổi và phê duyệt | Theo dõi người gửi, nội dung, quyết định và kết quả thực hiện, gồm gói miễn phí |

### 5.6. Ra/vào CLB — 4 chức năng

| Mã | Tính năng | Kết quả người dùng nhận được |
|---|---|---|
| ACC01 | Mã sử dụng | Cấp/thu hồi mã, xử lý mất hoặc đổi người sử dụng |
| ACC02 | Check-in | Kiểm tra quyền tại CLB/thời điểm vào và ghi lý do nếu từ chối |
| ACC03 | Check-out | Ghi nhận kết thúc lượt vào, không trừ thêm lượt do ra khỏi CLB |
| ACC04 | Theo dõi và đối soát ra/vào | Xem người đang ở CLB, lịch sử và sửa sai có kiểm soát |

### 5.7. Lịch lớp, PT và đặt chỗ — 8 chức năng

| Mã | Tính năng | Kết quả người dùng nhận được |
|---|---|---|
| SCH01 | Lịch buổi và lịch lặp | Tạo lịch lớp/PT, thời gian, phòng và sức chứa |
| SCH02 | Phân giáo viên | Chọn người đủ vai trò và còn lịch rảnh |
| SCH03 | Đặt chỗ và giữ lượt | Kiểm tra gói, sức chứa, lịch khách; giữ đúng số lượt cần thiết |
| SCH04 | Danh sách chờ | Theo dõi khách chờ và xác nhận khi có chỗ theo chính sách |
| SCH05 | Đổi/hủy lịch | Phân biệt khách hủy chỗ và CLB hủy cả buổi; xử lý lượt liên quan |
| SCH06 | Buổi thử | Đặt buổi thử, ghi kết quả để tiếp tục tư vấn |
| SCH07 | Điểm danh và kết thúc buổi | Ghi người tham dự, vắng mặt, người thực dạy và lượt bị trừ |
| SCH08 | Sửa sai điểm danh | Sửa kết quả có lý do, kiểm tra tác động đến lượt và tiền dạy |

### 5.8. Nhân sự, lịch làm việc và lương — 11 chức năng

| Mã | Tính năng | Kết quả người dùng nhận được |
|---|---|---|
| HR01 | Hồ sơ, vai trò và nghỉ việc | Theo dõi nhân viên/CLB làm việc, ngày hiệu lực và nhiệm vụ phải bàn giao |
| HR02 | Ca làm việc | Quản lý tạo/đổi ca, hỗ trợ ca qua đêm và kiểm tra lịch bị ảnh hưởng |
| HR03 | Chấm công thực tế | Ghi vào/ra và nghỉ giữa giờ; nhận diện thiếu dữ liệu |
| HR04 | Điều chỉnh và duyệt công | Sửa sai có lý do và duyệt số liệu dùng tính lương |
| HR05 | Nghỉ phép | Gửi/duyệt phép và xử lý ca, buổi dạy, hẹn bị ảnh hưởng |
| HR06 | Điều kiện tính lương | Lưu mức lương/đơn giá có hiệu lực, theo công thức được duyệt |
| HR07 | Tiền dạy và hoa hồng | Ghi nhận, duyệt và điều chỉnh thu nhập theo nguồn nghiệp vụ |
| HR08 | Bảng lương nháp | Tổng hợp công, thu nhập và điều chỉnh cho từng kỳ |
| HR09 | Duyệt/khóa bảng lương | Chốt số liệu và xử lý sai sót sau khóa theo thẩm quyền |
| HR10 | Chi lương | Ghi các lần chi và khoản còn phải trả, đối soát lịch sử |
| HR11 | Lịch bận và lịch rảnh | Xem tổng hợp ca, phép, dạy, tư vấn và bận riêng để phân công |

### 5.9. Báo cáo — 4 chức năng

| Mã | Tính năng | Kết quả người dùng nhận được |
|---|---|---|
| RPT01 | Chỉ tiêu và cam kết | Giao chỉ tiêu theo kỳ/phạm vi đã thống nhất và so sánh thực hiện |
| RPT02 | Kinh doanh và công nợ | Xem giá trị bán, tiền thu/hoàn, nợ và doanh số được phân chia |
| RPT03 | Hội viên và sử dụng | Xem hội viên, gói, lượt vào, buổi học/thử và vắng mặt |
| RPT04 | Công, thu nhập và lương | Đối soát công đã duyệt, tiền dạy/hoa hồng, lương và tiền đã chi |

### 5.10. Quản trị — 5 chức năng

| Mã | Tính năng | Kết quả người dùng nhận được |
|---|---|---|
| ADM01 | Doanh nghiệp, CLB và không gian | Cấu hình tổ chức, phòng/khu vực, múi giờ và sức chứa; khởi tạo doanh nghiệp do bộ phận vận hành thực hiện |
| ADM02 | Tài khoản | Tạo/khóa tài khoản gắn nhân viên và đơn vị sử dụng |
| ADM03 | Phân quyền | Cấp quyền thao tác, CLB và thông tin được xem |
| ADM04 | Lịch sử thao tác | Tra cứu ai thay đổi nội dung gì, khi nào và vì sao |
| ADM05 | Tham số vận hành | Quản lý các tham số đã thống nhất; không bao gồm tự viết công thức/quy trình tùy ý |

## 6. Các luồng xử lý để duyệt

### 6.1. Hành trình tổng thể của khách

```mermaid
flowchart TD
    A[Tiếp nhận hoặc tìm hồ sơ khách] --> B[Chăm sóc và tìm hiểu nhu cầu]
    B --> C[Cơ hội bán]
    C --> D[Tư vấn / tham quan / buổi thử nếu cần]
    D --> E{Khách quyết định mua?}
    E -->|Chưa mua| F[Ghi kết quả và việc theo dõi hoặc lý do không mua]
    E -->|Mua| G[Lập và xác nhận đơn]
    G --> H[Thu và xác minh tiền hoặc duyệt gói miễn phí]
    H --> I[Cấp gói và hồ sơ hội viên có định danh]
    I --> J[Kiểm tra điều kiện kích hoạt]
    J --> K[Đặt lịch / vào CLB / sử dụng dịch vụ]
    K --> L[Chăm sóc sau bán và tái tục]
    L --> C
```

Sơ đồ thể hiện hành trình thường gặp, không bắt khách phải tham quan hoặc tập thử trước khi mua. Có thể chăm sóc khách chưa mở cơ hội. Điều kiện cấp và kích hoạt cụ thể được chốt tại mục 9.

### L01 — Tiếp nhận khách và phân công chăm sóc

**Người thực hiện:** Sale/CS; quản lý phân công khi cần. **Bắt đầu:** có khách liên hệ hoặc đến CLB. **Liên quan:** CRM01–05, CRM09.

1. Tìm hồ sơ theo tên/số điện thoại/mã trong phạm vi được phép.
2. Chọn hồ sơ đã có hoặc tạo mới; khi thấy thông tin trùng, nhân viên xác minh trước khi chọn, không tự gộp.
3. Ghi CLB tiếp nhận, nguồn khách và nhu cầu. Phân công người chăm sóc khách tại CLB.
4. Nếu có nhu cầu mua cụ thể, mở cơ hội và giao người phụ trách; nhu cầu mới có thể tạo cơ hội khác trên cùng khách.
5. Ghi việc tiếp theo, người được giao và hạn xử lý nếu có.

**Kết thúc:** khách được tiếp nhận và có trách nhiệm chăm sóc rõ ràng. **Ngoại lệ:** chưa xác định người chăm sóc thì hiển thị trong danh sách chưa phân công; không tự gán cho tài khoản quản trị. Mua tại CLB thứ hai vẫn dùng hồ sơ chung nhưng phân công theo CLB đó.

### L02 — Chăm sóc, tư vấn, tham quan và buổi thử

**Người thực hiện:** Sale/CS, lễ tân và PT theo từng bước. **Liên quan:** CRM04–06, SCH06, HR11.

1. Nhân viên mở danh sách việc được giao, ưu tiên việc quá hạn/hôm nay.
2. Ghi kết quả liên hệ; tạo việc theo dõi tiếp nếu cần. Người được giao và người thực sự liên hệ được phân biệt.
3. Nếu khách đặt hẹn, chọn ngày giờ, thời lượng, CLB và người phụ trách; kiểm tra lịch rảnh trước khi xác nhận.
4. Khi khách đến, lễ tân ghi nhận tham quan. Nếu khách tập thử, đặt buổi thử theo lịch và sức chứa riêng.
5. Ghi kết quả tư vấn/tham quan/thử; cập nhật cơ hội hoặc lý do chưa mua.

**Kết thúc:** có lịch sử tương tác và bước tiếp theo. **Ngoại lệ:** hẹn bị hủy/vắng không tự kết luận mất cơ hội; việc gọi lại có hạn không mặc nhiên chiếm lịch như cuộc hẹn; tham quan không tự trừ lượt tập. Lịch bận riêng chỉ hiển thị “bận” cho người không có quyền xem chi tiết.

### L03 — Bán dịch vụ, thu tiền và cấp gói

**Người thực hiện:** Sale → thu ngân/kế toán → người có quyền cấp gói. **Liên quan:** SAL01/03–06, FIN01–03, CRM07, MEM01–03.

1. Sale chọn dịch vụ, người trả tiền, người sử dụng, CLB và điều kiện bán.
2. Áp giá/ưu đãi theo thẩm quyền; lập hợp đồng và lịch thanh toán nếu có.
3. Xác nhận đơn. Thu ngân ghi khoản tiền, phương thức và chứng từ; người có quyền xác minh khoản thu.
4. Khoản thu dương đầu tiên đã xác minh trên đơn đã xác nhận làm cơ hội được ghi nhận bán thành công.
5. Cấp gói cho đúng người sử dụng; tạo hồ sơ hội viên nếu người đó chưa có.
6. Kiểm tra điều kiện kích hoạt: thời điểm bắt đầu, thanh toán, ký hợp đồng và các chính sách được chốt. Hiển thị rõ điều kiện còn thiếu.

**Kết thúc:** đơn, tiền và gói truy vết được với nhau; người dùng biết gói đã được dùng hay còn chờ. **Ngoại lệ:** tiền chờ xác minh chưa tính là thu; ký hợp đồng chưa tự cho phép tập; người trả tiền không tự được nhận gói; nhấn xác nhận nhiều lần không cấp thêm gói.

### L04 — Bán tại quầy và gói miễn phí

**Người thực hiện:** lễ tân/thu ngân; quản lý duyệt gói miễn phí. **Liên quan:** SAL02, FIN02, MEM02/03/10.

**Bán tại quầy:** chọn vé/hàng → xác nhận giá → thu và xác minh → phát hành chứng từ → cấp quyền dùng vé nếu là dịch vụ. Hàng bán lẻ không sinh gói. Vé được phép vô danh không tạo hồ sơ hội viên giả; cần chốt những loại vé được áp dụng.

**Gói miễn phí:** lập đơn thể hiện giá bằng không → gửi yêu cầu có lý do → người có quyền duyệt → áp dụng quyết định và cấp/kích hoạt theo điều kiện → ghi nhận nguồn quyết định. Không tạo khoản thu giả để ép cơ hội thành công. Bị từ chối thì gói chưa được kích hoạt.

### L05 — Đặt lớp/PT, tham dự và tính lượt

**Người thực hiện:** quản lý lịch → Sale/CS đặt chỗ → PT/giáo viên điểm danh. **Liên quan:** SCH01–08, MEM09, HR07/11.

1. Quản lý tạo buổi với thời gian, CLB, phòng, sức chứa và người dạy phù hợp.
2. Chọn khách, kiểm tra quyền gói tại thời điểm học, số lượt còn, lịch khách và chỗ trống.
3. Xác nhận chỗ và giữ lượt theo chính sách. Nếu hết chỗ, đưa vào danh sách chờ nếu được phép.
4. Khi có chỗ, kiểm tra lại điều kiện trước khi chuyển khách chờ thành đặt chỗ xác nhận.
5. Đến buổi, ghi nhận có mặt/vắng, kết quả và người thực dạy. Trừ hoặc giải phóng lượt theo chính sách được duyệt.
6. Ghi nhận tiền dạy theo buổi hợp lệ và điều kiện thu nhập đã chốt.

**Ngoại lệ:** hủy một chỗ khác với hủy cả buổi; cần xử lý từng khách khi CLB hủy. Sửa điểm danh phải đồng thời xem lại lượt và tiền dạy. Hai nhân viên cùng đặt chỗ cuối chỉ được xác nhận cho một khách. Danh sách chờ chưa được tính là chỗ hoặc lượt đã giữ.

### L06 — Check-in và check-out CLB

**Người thực hiện:** lễ tân/người kiểm soát ra vào. **Liên quan:** ACC01–04, MEM03/09.

1. Tra mã hoặc hồ sơ người sử dụng.
2. Kiểm tra đúng người, CLB, thời gian và quyền gói; xét bảo lưu, khóa hồ sơ và công nợ theo chính sách.
3. Nếu hợp lệ, ghi lượt vào và trừ quyền ra/vào nếu gói có quy định. Nếu không, hiển thị lý do để xử lý.
4. Khi ra, đóng lượt đang mở; không trừ thêm lượt chỉ vì check-out.

**Ngoại lệ:** quét lặp không tạo lượt vào lặp; mất mã cần thu hồi mã cũ; quên check-out vào danh sách cần xử lý. Được vào CLB không tự đồng nghĩa đã tham dự lớp/PT.

### L07 — Bảo lưu, đổi gói, chuyển nhượng và hủy

**Người thực hiện:** CS gửi → quản lý duyệt → người có quyền thực hiện. **Liên quan:** MEM05–10, FIN05/06, SCH05.

```mermaid
flowchart LR
    A[Gửi yêu cầu và lý do] --> B[Kiểm tra điều kiện và tác động]
    B --> C{Duyệt?}
    C -->|Không| D[Ghi lý do từ chối]
    C -->|Có| E[Quyết định được duyệt]
    E --> F[Kiểm tra lại và áp dụng]
    F --> G[Cập nhật quyền, lịch và nghĩa vụ liên quan]
```

1. CS chọn gói và loại yêu cầu, ghi thời điểm mong muốn, lý do và nội dung thay đổi.
2. Người duyệt kiểm tra điều kiện, lượt đã dùng, lịch tương lai, tiền còn phải thu/hoàn và tác động tới người dùng.
3. Chấp thuận hoặc từ chối có lý do. Không cho phép sửa trực tiếp ngày hết hạn/người sử dụng để bỏ qua quy trình.
4. Trước khi áp dụng, kiểm tra gói có thay đổi sau lúc gửi không. Nếu có thay đổi ảnh hưởng quyết định, cần đánh giá lại.
5. Áp dụng đúng một lần; cập nhật lịch, mã sử dụng, tiền/lượt và thông báo kết quả cho bộ phận phụ trách.

**Phân biệt cần duyệt:** bảo lưu là tạm dừng theo khoảng thời gian; cộng hạn là kéo dài gói hiện có; tái tục là mua chu kỳ mới; chuyển nhượng đổi người sử dụng; hủy dừng quyền. Tăng hạn do bảo lưu, phí chuyển/đổi/hủy và tiền được hoàn chưa được tự mặc định, xem mục 9.

### L08 — Xếp ca, lịch bận và nghỉ phép

**Người thực hiện:** quản lý/HR xếp ca; nhân viên gửi phép/bận theo quyền. **Liên quan:** HR02/05/11, SCH02/05, CRM05.

1. Quản lý tạo ca, gồm cả ca qua đêm; nhân viên khai báo bận hoặc gửi nghỉ phép theo quy định.
2. Trước khi duyệt phép/đổi ca, xem các buổi dạy, tư vấn và công việc có lịch bị ảnh hưởng.
3. Chọn người thay thế, đổi giờ hoặc hủy có lý do; kiểm tra lại lịch của người thay thế.
4. Hoàn tất khi các xung đột đã được xử lý; lịch tổng hợp phản ánh kết quả mới.

**Ngoại lệ:** phép chưa duyệt không tự được coi là phép đã duyệt; không dựa vào màn hình từng thấy “rảnh” để bỏ qua kiểm tra khi lưu. Thời gian nghỉ thực tế dùng tính công được ghi riêng với lịch nghỉ dự kiến.

### L09 — Chấm công, thu nhập và chi lương

**Người thực hiện:** nhân viên → người duyệt công/thu nhập → HR/kế toán → người duyệt bảng lương. **Liên quan:** HR03/04/06–10, SAL05, SCH07/08.

1. Ghi thời gian làm thực tế và nghỉ giữa giờ; đánh dấu thiếu giờ vào/ra hoặc dữ liệu bất thường.
2. Sửa sai có lý do và duyệt công. Ghi/duyệt tiền dạy và hoa hồng theo nguồn đã chốt.
3. Lập bảng lương nháp từ công và thu nhập đã duyệt, áp điều kiện lương đúng thời điểm.
4. Đối soát, duyệt và khóa bảng lương. Không tự tính lại bảng đã khóa bằng mức lương mới.
5. Ghi nhận từng lần chi, số còn phải trả; xử lý sai sót theo quy trình điều chỉnh được duyệt.

**Ngoại lệ:** thiếu check-out không tự coi là làm tới hiện tại; điểm danh sửa sau khóa lương phải có cách điều chỉnh phù hợp. Công thức lương, hoa hồng và thu nhập chịu mục 9, chưa thể coi là tính tự động với mọi quy định.

### L10 — Bàn giao và nghỉ việc

**Người thực hiện:** HR và quản lý CLB. **Liên quan:** HR01/02/11, CRM04/09, MEM04.

1. Ghi ngày nghỉ việc và lập danh sách trách nhiệm: khách, cơ hội, gói phụ trách, việc chưa xong, ca, hẹn và buổi dạy tương lai.
2. Chỉ định người nhận phù hợp theo từng CLB và từng loại trách nhiệm.
3. Kiểm tra người nhận còn làm việc, đủ vai trò và không trùng lịch.
4. Bàn giao có thời điểm hiệu lực; giữ lịch sử người phụ trách cũ. Nếu chưa xử lý xong, hiển thị các hạng mục còn tồn và người chịu trách nhiệm.
5. Khóa tài khoản theo thời điểm hiệu lực; giữ hồ sơ phục vụ đối soát doanh số, công và lương.

**Ngoại lệ:** khóa tài khoản không có nghĩa công việc đã bàn giao xong. Không chuyển toàn bộ doanh số hoặc buổi đã dạy sang người nhận bàn giao.

### L11 — Tái tục và chăm sóc sau bán

**Người thực hiện:** Sale/CS theo phân công. **Liên quan:** CRM08/09, MEM06/10.

1. Xem gói sắp hết hạn theo ngưỡng nhắc được duyệt.
2. Giao việc cho người chăm sóc phù hợp tại CLB; ghi kết quả liên hệ.
3. Nếu khách có nhu cầu, mở cơ hội tái tục gắn gói nguồn, tránh mở trùng việc/cơ hội đang xử lý.
4. Nếu mua chu kỳ mới, thực hiện luồng bán; nếu cộng hạn gói hiện tại, thực hiện quy trình thay đổi gói.
5. Nếu không tái tục, ghi lý do và kế hoạch chăm sóc tiếp nếu có.

### L12 — Điều chỉnh tiền và đối soát

**Người thực hiện:** kế toán/thu ngân và người duyệt. **Liên quan:** FIN01–06, RPT02.

1. Xác định giao dịch nguồn, lý do điều chỉnh và tác động tới gói/hợp đồng.
2. Nếu giảm nghĩa vụ khách phải trả, lập điều chỉnh được duyệt và phân vào đúng dịch vụ/đợt thanh toán.
3. Nếu cần trả tiền đã thu, lập khoản hoàn riêng theo khoản thu nguồn, xác minh và ghi nhận kết quả.
4. Đối soát số đã thu, đã hoàn, nghĩa vụ sau giảm và nợ còn lại; kiểm tra tổng các đợt khớp toàn đơn.
5. Cập nhật tác động tới doanh số/hoa hồng/quyền gói theo chính sách được chốt.

**Ví dụ minh họa:** nghĩa vụ ban đầu 10 triệu, đã thu 4 triệu; giảm nghĩa vụ 1 triệu thì còn phải thu 5 triệu nếu không có giao dịch khác. Nếu đồng thời hoàn 1 triệu từ khoản đã thu, thu ròng còn 3 triệu và nợ còn 6 triệu. Đây là ví dụ đối soát, không phải chính sách hoàn tiền của CLB.

## 7. Thông tin, màn hình và báo cáo cần có

### 7.1. Thông tin tối thiểu để vận hành

| Nhóm | Thông tin nghiệp vụ cần quản lý |
|---|---|
| Khách/cơ hội | Mã, họ tên, thông tin liên hệ phù hợp, nguồn, CLB, nhu cầu, người phụ trách, giai đoạn và lịch sử chăm sóc |
| Gói | Người sử dụng, dịch vụ, thời hạn, CLB được dùng, quyền/lượt, điều kiện kích hoạt, trạng thái và thay đổi đã duyệt |
| Đơn/tiền | Người trả, dịch vụ, giá/ưu đãi đã chốt, hợp đồng, lịch phải thu, chứng từ thu/hoàn/điều chỉnh |
| Lịch | Loại buổi, thời gian, CLB/phòng, sức chứa, nhân viên, người tham gia, kết quả và lý do thay đổi |
| Nhân viên | Hồ sơ, vai trò, CLB làm việc, ngày hiệu lực, ca/phép/công và điều kiện thu nhập theo quyền |
| Phê duyệt | Người gửi, đề xuất, lý do, người quyết định, thời điểm và kết quả thực hiện |

Danh sách trường bắt buộc, mẫu nhập và mẫu chứng từ sẽ được chốt sau khi duyệt phạm vi. Không yêu cầu thu thập thông tin cá nhân không phục vụ nghiệp vụ đã thống nhất.

### 7.2. Nhóm màn hình chính

- **Khách hàng:** tìm kiếm và hồ sơ tổng hợp, các cơ hội, lịch sử chăm sóc và gói được phép xem.
- **Cơ hội và việc của tôi:** danh sách/bảng giai đoạn, người phụ trách, việc quá hạn và việc tiếp theo.
- **Bán hàng và công nợ:** đơn, hợp đồng, thu/hoàn, lịch phải thu và chứng từ.
- **Hội viên:** hồ sơ, gói, lượt, người phụ trách và yêu cầu thay đổi.
- **Lịch vận hành:** lớp/PT/tư vấn, lịch nhân viên, đặt chỗ và danh sách chờ.
- **Lễ tân:** tham quan, bán nhanh, check-in/out và trường hợp cần xử lý.
- **Nhân sự:** hồ sơ, ca/phép/công, tiền dạy/hoa hồng và bảng lương.
- **Hàng đợi duyệt:** các yêu cầu chờ quyết định hoặc chờ thực hiện theo quyền.
- **Báo cáo/quản trị:** số liệu theo CLB/doanh nghiệp, tài khoản, quyền và lịch sử thao tác.

### 7.3. Báo cáo cần thống nhất ý nghĩa

| Nhóm chỉ số | Nội dung cần xem | Tránh hiểu nhầm |
|---|---|---|
| Chăm sóc | Cơ hội theo nguồn/giai đoạn, việc quá hạn, chuyển đổi | Một khách có nhiều cơ hội; không đếm số lần gọi thành số khách |
| Bán hàng | Giá trị đơn/hợp đồng, số cơ hội thành công | Bán thành công không đồng nghĩa đã thu đủ |
| Tiền và nợ | Thu đã xác minh, hoàn, thu ròng, giảm nghĩa vụ, nợ đến hạn/quá hạn | Không cộng giảm nghĩa vụ thành hoàn tiền |
| Hội viên | Người có quyền dùng hợp lệ, gói đang hoạt động/sắp hết | Một người nhiều gói không được đếm thành nhiều người |
| Sử dụng | Lượt vào, đặt chỗ, buổi đã học, buổi thử, vắng | Check-in CLB khác thực học; danh sách chờ khác đặt chỗ xác nhận |
| Nhân sự | Công đã duyệt, buổi thực dạy, thu nhập, lương đã chi/còn phải chi | Doanh số phân chia khác tiền thu của CLB |

Mỗi báo cáo cần lọc thời gian/CLB/phạm vi được xem và truy về nguồn nghiệp vụ. Công thức tỷ lệ chuyển đổi, chỉ tiêu doanh số và phân bổ nhân sự nhiều CLB phải được duyệt trước khi dùng đánh giá hiệu suất.

## 8. Tình huống nghiệm thu nghiệp vụ trọng yếu

Đây là tình huống để người dùng xác nhận mong muốn và dùng kiểm tra khi phần mềm được xây dựng; không phải tuyên bố hệ thống đã thực hiện được.

| Mã | Tình huống | Kết quả mong muốn |
|---|---|---|
| AT01 | Một khách mua ở hai CLB cùng doanh nghiệp | Một hồ sơ người, phân công và quyền xem theo CLB |
| AT02 | Hai người dùng chung số điện thoại | Cảnh báo trùng nhưng cho xử lý hai hồ sơ đúng thực tế |
| AT03 | CS gọi khách chưa có cơ hội bán | Ghi nhận được lịch sử và việc tiếp theo |
| AT04 | Đổi người chăm sóc khách | Giữ lịch sử; không tự đổi người hưởng doanh số hoặc PT |
| AT05 | Có đơn nhưng tiền chưa xác minh | Chưa ghi nhận bán thành công theo khoản thu đó |
| AT06 | Gửi lại thao tác xác nhận thu/cấp gói | Không phát sinh thêm tiền, gói hoặc lượt |
| AT07 | Phụ huynh thanh toán cho con | Gói cấp cho con; giữ đúng người thanh toán |
| AT08 | Gói miễn phí chưa được duyệt | Chưa được kích hoạt qua đường tắt |
| AT09 | Hội viên có một gói hết hạn, một gói hợp lệ | Xem và sử dụng đúng quyền của từng gói |
| AT10 | Hai người đặt chỗ cuối cùng lúc | Không vượt sức chứa; xử lý người còn lại theo danh sách chờ |
| AT11 | PT có hẹn tư vấn trùng buổi dạy | Không xác nhận hai lịch trùng; yêu cầu xử lý |
| AT12 | Duyệt phép/đổi ca ảnh hưởng buổi đã đặt | Có danh sách ảnh hưởng và giải quyết trước hoàn tất |
| AT13 | Ca bắt đầu tối, kết thúc sáng hôm sau | Ghi nhận đúng thời gian, không tách sai ngày |
| AT14 | Khách vào CLB nhưng không dự lớp | Không tự ghi có mặt tại lớp |
| AT15 | Chuyển nhượng/hủy gói có lịch tương lai | Xử lý lịch và mã cũ, giữ lịch sử người đã dùng |
| AT16 | Sửa điểm danh sau khi đã tính tiền dạy | Có đối soát và điều chỉnh liên quan, không tính đôi |
| AT17 | Nhân viên nghỉ việc | Bàn giao khách/gói/việc/lịch; giữ công, doanh số và lương cũ |
| AT18 | Giảm nghĩa vụ kèm hoàn tiền | Nợ từng đợt và toàn đơn khớp các chứng từ thực tế |
| AT19 | Nhân viên không có quyền xem lương/xuất dữ liệu | Không xem/xuất được dù biết mã hồ sơ |
| AT20 | Quản trị VFL truy cập doanh nghiệp khác | Bị từ chối; dữ liệu các doanh nghiệp độc lập |

## 9. Chính sách cần người dùng chốt

Các câu hỏi này không phải mặc định đã được phê duyệt. Có thể duyệt phạm vi trước và giao người trả lời sau, nhưng phần bị ảnh hưởng chỉ triển khai khi có quyết định đủ rõ.

| Mã | Nội dung cần quyết định | Chức năng/luồng ảnh hưởng | Người phụ trách đề nghị | Quyết định / hạn chốt |
|---|---|---|---|---|
| Q01 | Gói bắt đầu từ ngày mua, ngày chọn hay lần dùng đầu? Cần ký và trả bao nhiêu để kích hoạt? Nợ quá hạn chặn dịch vụ nào? | CAT02, MEM03, FIN04, L03/06 | Kinh doanh + kế toán + vận hành | Chưa chốt |
| Q02 | Trường hợp nào tái tục tạo chu kỳ mới, trường hợp nào cộng hạn? Cộng tháng/ngày và gói chồng thời gian xử lý thế nào? | MEM06, CRM08, L11 | Kinh doanh + vận hành | Chưa chốt |
| Q03 | Gói gia đình dùng chung lượt hay mỗi người riêng? Dùng liên CLB thế nào? Loại vé nào vô danh? | CAT03/04, MEM02, SAL02 | Vận hành + kinh doanh | Chưa chốt |
| Q04 | Bảo lưu tối đa bao nhiêu lần/ngày, có phí và có cộng hạn không? Xử lý lịch đã đặt thế nào? | MEM05, L07 | Vận hành | Chưa chốt |
| Q05 | Nâng gói/chuyển nhượng/hủy: điều kiện, phí, tiền/lượt quy đổi, quyền cũ và khoản được hoàn? | MEM07/08/10, FIN05/06 | Vận hành + kế toán | Chưa chốt |
| Q06 | Đặt trước bao lâu, giữ chỗ trong bao lâu, hủy trễ/vắng có trừ lượt/phí không? Danh sách chờ ưu tiên và xác nhận thế nào? | SCH03–07, L05 | Vận hành | Chưa chốt |
| Q07 | Check-in dùng nhiều gói thì chọn quyền nào? Quên check-out, vào lại và sửa sai xử lý thế nào? | ACC, MEM09, L06 | Vận hành + lễ tân | Chưa chốt |
| Q08 | Doanh số/hoa hồng theo đơn hay thu tiền, trước/sau thuế/hoàn? Chia Sale/PT và điều chỉnh khi hoàn thế nào? | SAL05, HR07, RPT02 | Kinh doanh + kế toán | Chưa chốt |
| Q09 | Công thức lương/tiền dạy, làm thêm, đi muộn, phép hưởng lương và kỳ chốt? Sửa sau khóa xử lý kỳ nào? | HR03–10, L09 | HR + kế toán | Chưa chốt |
| Q10 | Ai được giảm giá, duyệt miễn phí, đổi gói, hoàn tiền, sửa công/lương? Hạn mức nào? Có cấm tự duyệt yêu cầu mình gửi không? | SAL03, MEM10, FIN, HR, ADM03 | Ban điều hành | Chưa chốt |
| Q11 | Nhắc tái tục trước bao lâu, giao cho ai? Nhắc trong CRM hay thêm email/kênh khác? Có hạn phản hồi chăm sóc không? | CRM04/08/09, L11 | Kinh doanh + CS | Chưa chốt |
| Q12 | Ai được tra cứu khách liên CLB, xem thông tin liên hệ đầy đủ và xuất dữ liệu? Ai được xem chi tiết lịch bận? | CRM01, HR11, ADM03 | Ban điều hành + vận hành | Chưa chốt |
| Q13 | Khi nghỉ việc, ai chịu trách nhiệm hạng mục chưa bàn giao? Khi nào khóa tài khoản và ngừng nhận lịch mới? | HR01, L10 | HR + quản lý CLB | Chưa chốt |
| Q14 | Mẫu hợp đồng/chứng từ, trường thông tin bắt buộc và định nghĩa từng chỉ tiêu báo cáo? | SAL06, RPT, mục 7 | Kế toán + kinh doanh + vận hành | Chưa chốt |

Nguyên tắc phân biệt khách/cơ hội/hội viên/gói và mốc bán thành công đã được đưa vào mục 4 theo trao đổi trước. Nếu người duyệt muốn thay đổi, ghi rõ thay đổi ở mục 10 thay vì tạo thêm cách hiểu song song.

## 10. Phiếu phản hồi và xác nhận phạm vi

### 10.1. Phản hồi theo tính năng hoặc luồng

Chọn một trạng thái: **Đồng ý / Đồng ý có điều chỉnh / Chuyển giai đoạn sau / Không triển khai**. Các ô trống không được hiểu là đồng ý.

| Mã tính năng/luồng/quy tắc | Trạng thái | Nội dung điều chỉnh và ví dụ mong muốn | Người phản hồi | Ngày |
|---|---|---|---|---|
| … | … | … | … | … |
| … | … | … | … | … |
| … | … | … | … | … |

### 10.2. Xác nhận theo nhóm

| Nhóm | Số chức năng đề xuất | Kết quả duyệt | Mã ngoại lệ/điều chỉnh |
|---|---:|---|---|
| Khách hàng và chăm sóc | 9 | Chưa duyệt | |
| Dịch vụ và chính sách bán | 4 | Chưa duyệt | |
| Bán hàng và hợp đồng | 6 | Chưa duyệt | |
| Thu tiền và công nợ | 6 | Chưa duyệt | |
| Hội viên và gói | 10 | Chưa duyệt | |
| Ra/vào CLB | 4 | Chưa duyệt | |
| Lịch và đặt chỗ | 8 | Chưa duyệt | |
| Nhân sự, công và lương | 11 | Chưa duyệt | |
| Báo cáo | 4 | Chưa duyệt | |
| Quản trị | 5 | Chưa duyệt | |
| **Tổng** | **67** | **Chưa duyệt** | |

**Đại diện nghiệp vụ duyệt:** …  
**Chức vụ / đơn vị:** …  
**Phiên bản được duyệt:** …  
**Ngày xác nhận:** …  
**Điều kiện kèm theo / chính sách còn chờ:** …

### 10.3. Bước tiếp theo sau duyệt

1. Tổng hợp phản hồi thành phiên bản đã duyệt, ghi rõ các chức năng được giữ/đổi/hoãn và người chịu trách nhiệm chính sách còn thiếu.
2. Với từng chức năng được duyệt, chốt trường thông tin, màn hình, quyền, công thức và tiêu chí nghiệm thu chi tiết.
3. Thiết kế hoặc cập nhật backend Java Spring Boot và cơ sở dữ liệu theo nghiệp vụ đã duyệt; đối chiếu lại các thiết kế trước đây, không mặc định giữ nguyên.
4. Triển khai theo hành trình vận hành đầy đủ, kiểm thử nội bộ và cho đại diện CLB nghiệm thu theo tình huống thực tế.

---

**Căn cứ biên soạn:** nội dung đã phân tích trong CRM_Phase_1_Function_Definition_v3.md và các trao đổi về vận hành VFL. Bản này lược bỏ cấu trúc bảng, mã lập trình và phương án triển khai để phục vụ duyệt nghiệp vụ. Tham khảo CRM nguồn mở đã được chuyển thành đề xuất phù hợp CLB; không làm phát sinh cam kết ngoài phạm vi ghi ở đây.
