import { request } from '../utils/http'
import type { EntityId } from '../utils/decimalString'
import type { PresalesStatus } from './presales'

export type ProjectDimension = 'INTEGRATION_PROJECT' | 'RD_PROJECT'
export type ProductDimension = 'HARDWARE_PRODUCT' | 'SOFTWARE_PRODUCT' | 'DEVICE_MODEL'
export type RankingSort = 'TOTAL' | 'LAST_YEAR' | 'LAST_3_MONTHS'

export interface RankingRow {
  targetId: EntityId
  targetNo: string
  targetName: string
  secondaryLabel: string | null
  archivedOrDisabled: boolean
  totalCount: number
  lastYearCount: number
  last3MonthsCount: number
}

export interface IssueRanking {
  businessDate: string
  lastYearFrom: string
  last3MonthsFrom: string
  sortBy: RankingSort
  items: RankingRow[]
}

export type TrendGranularity = 'MONTH' | 'YEAR'

export interface PresalesTrendQuery {
  volumeGranularity: TrendGranularity
  volumeYear?: number
  statusGranularity: TrendGranularity
  statusYear?: number
}

interface TrendPoint {
  period: string
  axisLabel: string
}

export interface PresalesTrendAnalytics {
  businessDate: string
  availableYears: number[]
  volume: {
    granularity: TrendGranularity
    year: number
    currentLabel: string
    previousLabel: string
    points: (TrendPoint & { currentCount: number; previousPeriod: string; previousCount: number })[]
  }
  statusGranularity: TrendGranularity
  statusYear: number
  byStatus: {
    status: PresalesStatus
    label: string
    total: number
    points: (TrendPoint & { count: number })[]
  }[]
}

export const analyticsApi = {
  presalesTrends: (params: PresalesTrendQuery) =>
    request<PresalesTrendAnalytics>({ url: '/analytics/presales-trends', params }),
  projectIssues: (projectType: ProjectDimension, sortBy: RankingSort) =>
    request<IssueRanking>({ url: '/analytics/project-issues', params: { projectType, sortBy } }),
  productIssues: (productType: ProductDimension, sortBy: RankingSort) =>
    request<IssueRanking>({ url: '/analytics/product-issues', params: { productType, sortBy } }),
  projectPresales: (projectType: ProjectDimension, sortBy: RankingSort) =>
    request<IssueRanking>({ url: '/analytics/project-presales', params: { projectType, sortBy } }),
  productPresales: (productType: ProductDimension, sortBy: RankingSort) =>
    request<IssueRanking>({ url: '/analytics/product-presales', params: { productType, sortBy } }),
}
