/** 色版行（覆盖色版）只读表格的数据形状：产品 / 色版号 / 名称 / 色号 / 版本。 */
export interface CoverageStyleRow {
  key: string | number
  productLabel: string
  styleNo: string
  name: string
  colorNo: string
  versionLabel: string
}
