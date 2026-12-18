import { createRouter, createWebHistory } from 'vue-router'
import type { RouteRecordRaw } from 'vue-router'

// 简易顶部进度条，不阻塞 UI
let progressTimer: ReturnType<typeof setTimeout> | null = null
let progressEl: HTMLElement | null = null

function startProgress() {
  // 如果已有进度条，重置
  if (progressEl) progressEl.remove()

  progressEl = document.createElement('div')
  progressEl.className = 'route-progress'
  progressEl.style.cssText =
    'position:fixed;top:0;left:0;width:0;height:2px;background:#409eff;z-index:99999;transition:width 0.2s ease;'
  document.body.appendChild(progressEl)

  // 动画推进到 80%
  requestAnimationFrame(() => {
    if (progressEl) progressEl.style.width = '80%'
  })

  // 超时保护：5 秒后强制完成
  progressTimer = setTimeout(() => endProgress(), 5000)
}

function endProgress() {
  if (progressTimer) {
    clearTimeout(progressTimer)
    progressTimer = null
  }
  if (progressEl) {
    progressEl.style.width = '100%'
    setTimeout(() => {
      if (progressEl) {
        progressEl.remove()
        progressEl = null
      }
    }, 300)
  }
}
export const constantRoutes: RouteRecordRaw[] = [
  {
    path: '/production-material',
    component: () => import('@/layout/index.vue'),
    meta: { hidden: true },
    children: [
      {
        path: 'calculation',
        name: 'WorkOrderMaterialCalculationPreview',
        component: () => import('@/views/production/order/material-calculation/index.vue'),
        meta: {
          hidden: true,
          title: '工单用料计算',
          // dev-20261218-004：页面同时服务提交生产（销售）与工单执行（生产），
          // 权限按来源 OR；与后端 /production/material-plan/preview 保持一致。
          permission: ['production:order:view', 'sales:order:view'],
        },
      },
    ],
  },
  {
    // 「提交生产」第一版独立预览（dev-20261218-001）：隐藏路由，只在直接 URL 打开，主界面不加入口
    path: '/sales/order/submit-production',
    component: () => import('@/layout/index.vue'),
    meta: { hidden: true },
    children: [
      {
        path: ':orderId',
        name: 'SubmitProductionPreview',
        component: () => import('@/views/sales/order/submit-production/index.vue'),
        meta: { hidden: true, title: '提交生产（预览）' },
      },
    ],
  },
  // 旧印刷模型三页与旧菲林档案/实体底片页已退役（任务码 dev-20261208-153）：
  // 菲林中心只保留 产品菲林/底片/网版/整链追溯，旧地址不再做兼容重定向。
  {
    // 2026-09-29（dev-20260929-007）：单页工作台后，旧「来料检验单」子页改为重定向 ——
    // 历史链接/待办通知不失效，落到 /inventory/iqc 并自动选中该批次（附带原 action 参数）。
    path: '/inventory/iqc-detail/:inboundId',
    redirect: (to) => ({
      path: '/inventory/iqc',
      query: { ...to.query, inboundId: String(to.params.inboundId) },
    }),
  },
  {
    // 来料检验 P0 合并（dev-20261117-022）：原「来料检验批」菜单并入 /inventory/iqc 的
    // 「检验批台账」页签；旧书签与外部链接重定向，不 404。
    path: '/quality/lot/iqc',
    redirect: { path: '/inventory/iqc', query: { tab: 'lots' } },
  },
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/login/index.vue'),
    meta: {
      title: '登录',
      hidden: true,
    },
  },
  // ============ 移动端 H5（扫码B，DEV-981） ============
  {
    path: '/m/login',
    name: 'MobileLogin',
    component: () => import('@/views/mobile/login.vue'),
    meta: {
      title: '移动登录',
      hidden: true,
    },
  },
  // ============ 移动端 H5（2026-09-04 应用化：MobileLayout 壳 + TabBar）============
  {
    path: '/m',
    component: () => import('@/layouts/MobileLayout.vue'),
    redirect: '/m/home',
    children: [
      {
        path: '/m/home',
        name: 'MobileHome',
        component: () => import('@/views/mobile/home.vue'),
        meta: {
          title: '首页',
          hidden: true,
        },
      },
      {
        path: '/m/report-approvals',
        name: 'MobileReportApprovals',
        component: () => import('@/views/mobile/report-approvals.vue'),
        meta: {
          title: '报工审批',
          hidden: true,
        },
      },
      {
        path: '/m/notices',
        name: 'MobileNotices',
        component: () => import('@/views/mobile/notices.vue'),
        meta: {
          title: '通知',
          hidden: true,
        },
      },
      {
        path: '/m/scan',
        name: 'MobileScan',
        component: () => import('@/views/mobile/scan.vue'),
        meta: {
          title: '扫码定位',
          hidden: true,
        },
      },
      {
        path: '/m/order',
        name: 'MobileOrder',
        component: () => import('@/views/mobile/order.vue'),
        meta: {
          title: '工单任务',
          hidden: true,
        },
      },
      {
        path: '/m/report',
        name: 'MobileReport',
        component: () => import('@/views/mobile/report.vue'),
        meta: {
          title: '报工',
          hidden: true,
        },
      },
      {
        path: '/m/reports',
        name: 'MobileReports',
        component: () => import('@/views/mobile/reports.vue'),
        meta: {
          title: '我的报工',
          hidden: true,
        },
      },
      {
        path: '/m/quality',
        name: 'MobileQuality',
        component: () => import('@/views/mobile/quality.vue'),
        meta: {
          title: '质检判定',
          hidden: true,
        },
      },
      {
        path: '/m/pick',
        name: 'MobilePick',
        component: () => import('@/views/mobile/pick.vue'),
        meta: {
          title: '生产领料',
          hidden: true,
        },
      },
      // 移动端派工（简易版）：入口按 production:task:view 显示，可派与否由后端 allowedActions 决定
      {
        path: '/m/dispatch',
        name: 'MobileDispatch',
        component: () => import('@/views/mobile/dispatch.vue'),
        meta: {
          title: '派工',
          hidden: true,
        },
      },
      // 移动端个人页（dev-20260922-010）：入口在顶部栏右上角（显示登录账号），页面为信息展示 + 改密码 + 退出
      {
        path: '/m/profile',
        name: 'MobileProfile',
        component: () => import('@/views/mobile/profile.vue'),
        meta: {
          title: '个人中心',
          hidden: true,
        },
      },
    ],
  },
  {
    path: '/demo/a4-print',
    name: 'A4PrintDemo',
    component: () => import('@/views/demo/A4PrintDemo.vue'),
    meta: {
      title: 'A4打印演示',
      hidden: true,
    },
  },
  {
    // 代码生成汇总页前端原型：演示数据，不走 sys_menu，仅通过 /demo/codegen 访问
    path: '/demo/codegen',
    name: 'CodeGenPrototype',
    component: () => import('@/layout/index.vue'),
    meta: {
      title: '代码生成汇总（原型）',
      hidden: true,
    },
    children: [
      {
        path: '',
        name: 'CodeGenPrototypeIndex',
        component: () => import('@/views/demo/codegen/index.vue'),
        meta: { title: '代码生成汇总（原型）', hidden: true },
      },
    ],
  },
  {
    path: '/print/quotation/:id',
    name: 'QuotationPrint',
    component: () => import('@/views/sales/quotation/print.vue'),
    meta: {
      title: '报价单打印',
      hidden: true,
    },
  },
  {
    path: '/sales/reconcile/print',
    name: 'SalesReconcilePrint',
    component: () => import('@/views/sales/reconcile/print.vue'),
    meta: { title: '业务对账单打印', hidden: true },
  },
  {
    path: '/sales/receipt/print/:id',
    name: 'SalesReceiptPrint',
    component: () => import('@/views/sales/receipt/print.vue'),
    meta: { title: '收款单打印', hidden: true },
  },
  {
    path: '/sales/invoice/print/:id',
    name: 'SalesInvoicePrint',
    component: () => import('@/views/sales/invoice/print.vue'),
    meta: { title: '销售发票打印', hidden: true },
  },
  {
    path: '/sales/delivery/print',
    name: 'SalesDeliveryPrint',
    component: () => import('@/views/sales/delivery/print.vue'),
    meta: { title: '送货单打印', hidden: true },
  },
  {
    path: '/sales/inquiry/print',
    name: 'SalesInquiryPrint',
    component: () => import('@/views/sales/inquiry/print.vue'),
    meta: { title: '询价单打印', hidden: true },
  },
  {
    path: '/sales/order/review-print',
    name: 'SalesOrderReviewPrint',
    component: () => import('@/views/sales/order/review-print.vue'),
    meta: { title: '订单评审表打印', hidden: true },
  },
  {
    path: '/purchase/plan/print',
    name: 'PurchasePlanPrint',
    component: () => import('@/views/purchase/plan/print.vue'),
    meta: { title: '采购计划打印', hidden: true },
  },
  {
    path: '/print/transfer/:id',
    name: 'TransferPrint',
    component: () => import('@/views/inventory/transfer/print.vue'),
    meta: {
      title: '调拨单打印',
      hidden: true,
    },
  },
  {
    path: '/print/stocktake/:id',
    name: 'StocktakePrint',
    component: () => import('@/views/inventory/stocktake/print.vue'),
    meta: {
      title: '盘点单打印',
      hidden: true,
    },
  },
  {
    path: '/print/work-spec/:productId',
    name: 'ProductSpecPrint',
    component: () => import('@/views/engineering/product-spec/print.vue'),
    meta: {
      title: '工程作业规范文档集预览',
      hidden: true,
    },
  },
  {
    path: '/print/sample-order/:id',
    name: 'SampleOrderPrint',
    component: () => import('@/views/sales/sample-order/print.vue'),
    meta: {
      title: '样品单打印',
      hidden: true,
    },
  },
  {
    path: '/print/sales-order-confirm/:orderId',
    name: 'SalesOrderConfirmPrint',
    component: () => import('@/views/sales/order/confirm-print.vue'),
    meta: {
      title: '销售订单确认书工作台',
      hidden: true,
    },
  },
  {
    path: '/print/requirement/:id',
    name: 'RequirementEcnPrint',
    component: () => import('@/views/biz/requirement/print.vue'),
    meta: {
      title: '工程变更通知打印',
      hidden: true,
    },
  },
  {
    path: '/print/semi-batch',
    name: 'SemiBatchLabelPrint',
    component: () => import('@/views/inventory/semi-ledger/print-batch.vue'),
    meta: {
      title: '半成品批次标签',
      hidden: true,
    },
  },
  {
    path: '/print/inbound/:id',
    name: 'InboundPrint',
    component: () => import('@/views/inventory/inbound/print.vue'),
    meta: {
      title: '入库单打印',
      hidden: true,
    },
  },
  {
    path: '/print/outbound/:id',
    name: 'OutboundPrint',
    component: () => import('@/views/inventory/outbound/print.vue'),
    meta: {
      title: '出库单打印',
      hidden: true,
    },
  },
  {
    path: '/print/purchase-order/:id',
    name: 'PurchaseOrderPrint',
    component: () => import('@/views/purchase/order/print.vue'),
    meta: {
      title: '采购订单打印',
      hidden: true,
    },
  },
  {
    path: '/print/production-order/:id',
    name: 'ProductionOrderPrint',
    component: () => import('@/views/production/order/print.vue'),
    meta: {
      title: '生产工单打印',
      hidden: true,
    },
  },
  {
    path: '/print/labels',
    name: 'LabelPrint',
    component: () => import('@/views/production/label-print/index.vue'),
    meta: {
      title: '标签打印',
      hidden: true,
    },
  },
  {
    path: '/print/quality/:id',
    name: 'QualityPrint',
    component: () => import('@/views/production/quality/print.vue'),
    meta: {
      title: '质检报告打印',
      hidden: true,
    },
  },
  {
    path: '/production/requirement-plan',
    name: 'ProductionRequirementPlan',
    component: () => import('@/layout/index.vue'),
    meta: {
      title: '需求计划',
      hidden: true,
    },
    children: [
      {
        path: '',
        name: 'ProductionRequirementPlanIndex',
        component: () => import('@/views/production/requirement-plan/index.vue'),
        meta: { title: '需求计划' },
      },
    ],
  },
  {
    path: '/production/quality-template',
    name: 'ProductionQualityTemplate',
    component: () => import('@/layout/index.vue'),
    meta: {
      title: '质量记录模板',
      hidden: true,
    },
    children: [
      {
        path: '',
        name: 'ProductionQualityTemplateIndex',
        component: () => import('@/views/production/quality-template/index.vue'),
        meta: { title: '质量记录模板', hidden: true },
      },
    ],
  },
  {
    path: '/production/quality-print',
    name: 'ProductionQualityPrint',
    component: () => import('@/layout/index.vue'),
    meta: { title: '质量记录打印中心', hidden: true },
    children: [
      {
        path: '',
        name: 'ProductionQualityPrintIndex',
        component: () => import('@/views/production/quality-print/index.vue'),
        meta: { title: '质量记录打印中心', hidden: true },
      },
    ],
  },
  {
    path: '/production/quality-print/print',
    name: 'ProductionQualityPrintPage',
    component: () => import('@/views/production/quality-print/print.vue'),
    meta: { title: '质量记录打印', hidden: true },
  },
  {
    path: '/production/report/print/:id',
    name: 'ProductionWorkReportPrint',
    component: () => import('@/views/production/report/print.vue'),
    meta: { title: '报工单打印', hidden: true },
  },
  {
    path: '/quality/print/lot-report',
    name: 'QualityLotReportPrint',
    component: () => import('@/views/quality/print/LotReportPage.vue'),
    meta: { title: '检验报告打印', hidden: true },
  },
  {
    path: '/production/quality-print/iqc-report',
    name: 'ProductionIqcReportPrint',
    component: () => import('@/views/production/quality-print/iqc-report.vue'),
    meta: { title: '进料检验报告', hidden: true },
  },
  {
    path: '/production/quality-print/daily-report',
    name: 'ProductionDailyReportPrint',
    component: () => import('@/views/production/quality-print/daily-report.vue'),
    meta: { title: '生产日报表', hidden: true },
  },
  {
    path: '/production/quality-print/first-piece',
    name: 'ProductionFirstPiecePrint',
    component: () => import('@/views/production/quality-print/first-piece.vue'),
    meta: { title: '首件检查表', hidden: true },
  },
  {
    path: '/production/quality-print/rework-form',
    name: 'ProductionReworkFormPrint',
    component: () => import('@/views/production/quality-print/rework-form.vue'),
    meta: { title: '返工返修单', hidden: true },
  },
  {
    path: '/404',
    name: 'NotFound',
    component: () => import('@/views/error/404.vue'),
    meta: {
      title: '404',
      hidden: true,
    },
  },
  {
    path: '/redirect/:path(.*)',
    name: 'Redirect',
    component: () => import('@/layout/redirect.vue'),
    meta: {
      hidden: true,
    },
  },
  // 首页作为静态路由，不需要权限控制
  {
    path: '/dashboard',
    name: 'Dashboard',
    component: () => import('@/layout/index.vue'),
    redirect: '/dashboard/index',
    meta: {
      title: '首页',
      icon: 'HomeFilled',
      affix: true,
      hidden: false,
      sort: 0,
    },
    children: [
      {
        path: 'index',
        name: 'DashboardIndex',
        component: () => import('@/views/dashboard/index.vue'),
        meta: {
          title: '首页',
          icon: 'HomeFilled',
          affix: true,
          hidden: true,
        },
      },
    ],
  },
  // 任务看板（jjx-kanban 合并）放在首页下面
  // ⚠️ name 不能叫 Kanban：数据库“车间看板”菜单 path=kanban 会自动生成同名路由，addRoute 会覆盖静态路由
  {
    path: '/kanban',
    name: 'TaskKanban',
    component: () => import('@/layout/index.vue'),
    redirect: '/kanban/index',
    meta: {
      title: '任务看板',
      icon: 'DataBoard',
      hidden: false,
      sort: 1,
    },
    children: [
      {
        path: 'index',
        name: 'TaskKanbanIndex',
        component: () => import('@/views/kanban/index.vue'),
        meta: {
          title: '任务看板',
          icon: 'DataBoard',
          hidden: true,
        },
      },
    ],
  },
  // 消息通知（放在任务看板下面，所有登录用户可见）
  {
    path: '/notification',
    name: 'Notification',
    component: () => import('@/layout/index.vue'),
    redirect: '/notification/index',
    meta: {
      title: '消息通知',
      icon: 'Bell',
      hidden: false,
      sort: 2,
    },
    children: [
      {
        path: 'index',
        name: 'NotificationIndex',
        component: () => import('@/views/notification/index.vue'),
        meta: {
          title: '消息通知',
          icon: 'Bell',
          hidden: true,
        },
      },
    ],
  },
  // 个人中心（顶栏头像下拉入口，不进菜单）
  {
    path: '/profile',
    name: 'Profile',
    component: () => import('@/layout/index.vue'),
    redirect: '/profile/index',
    meta: {
      title: '个人中心',
      icon: 'User',
      hidden: true,
    },
    children: [
      {
        path: 'index',
        name: 'ProfileIndex',
        component: () => import('@/views/system/user/profile/index.vue'),
        meta: {
          title: '个人中心',
          hidden: true,
        },
      },
    ],
  },
  // 产品工程独立子页（工艺路线/标准工序 新增编辑，无菜单项，静态注册隐藏路由）
  // 包裹在隐藏 Layout 下：保持左侧菜单/顶栏框架，页面内 router.push 使用 /product 前缀
  {
    path: '/product',
    component: () => import('@/layout/index.vue'),
    meta: { hidden: true },
    children: [
      {
        path: 'route',
        redirect: '/engineering/route',
        meta: { hidden: true },
      },
      {
        path: 'standard-process',
        redirect: '/engineering/standard-processes',
        meta: { hidden: true },
      },
    ],
  },
  // 工程打样工作台（隐藏路由：打样平台按钮进入，侧边栏不显示，标签页打开）
  {
    path: '/engineering-workbench',
    component: () => import('@/layout/index.vue'),
    meta: { hidden: true },
    children: [
      {
        path: 'workbench',
        name: 'SampleWorkbenchPage',
        component: () => import('@/views/engineering/sample-workbench/workbench.vue'),
        meta: { hidden: true, title: '工程打样工作台', permission: 'engineering:sample:workbench' },
      },
    ],
  },
]

const router = createRouter({
  history: createWebHistory(),
  routes: [
    // 根路径重定向到dashboard
    {
      path: '/',
      redirect: '/dashboard',
    },
    ...constantRoutes, // 默认加载静态路由
  ],
  scrollBehavior(to, from, savedPosition) {
    if (savedPosition) {
      return savedPosition
    } else {
      return { top: 0 }
    }
  },
})

// 路由切换顶部进度条
router.beforeEach((to, from, next) => {
  if (to.path !== from.path) {
    startProgress()
  }
  // 移动端路由守卫（DEV-981 扫码B）：/m/* 需登录，未登录跳 /m/login
  if (to.path.startsWith('/m/') && to.path !== '/m/login') {
    const token = localStorage.getItem('token')
    if (!token) {
      next({ path: '/m/login', query: { redirect: to.fullPath } })
      return
    }
  }
  next()
})

router.afterEach(() => {
  endProgress()
})

router.onError(() => {
  endProgress()
})

export default router
