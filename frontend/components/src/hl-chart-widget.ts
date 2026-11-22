import { LitElement, html, css, type PropertyValues } from 'lit';
import { customElement, property, query } from 'lit/decorators.js';
import { Chart, registerables, type ChartConfiguration } from 'chart.js';
import { baseStyles } from './shared.js';
import type { ChartDataset } from './types.js';

Chart.register(...registerables);

const PALETTE = ['#4f46e5', '#16a34a', '#d97706', '#dc2626', '#0891b2', '#9333ea'];

/**
 * Thin, declarative wrapper around Chart.js. Pass `labels` + `datasets`; the chart
 * is created once and updated in place on subsequent property changes (no flicker).
 */
@customElement('hl-chart-widget')
export class HlChartWidget extends LitElement {
  static styles = [
    baseStyles,
    css`
      .wrap { position: relative; height: var(--hl-chart-height, 220px); margin-top: 8px; }
      .empty { display: grid; place-items: center; height: 100%; }
    `
  ];

  @property() type: 'line' | 'bar' | 'doughnut' = 'line';
  @property() heading = '';
  @property() subtitle = '';
  @property({ attribute: false }) labels: string[] = [];
  @property({ attribute: false }) datasets: ChartDataset[] = [];
  /** Render y-axis as a percentage of 0..1 values. */
  @property({ type: Boolean }) percent = false;
  @property({ type: Boolean }) stacked = false;

  @query('canvas') private canvas!: HTMLCanvasElement;
  private chart?: Chart;

  private config(): ChartConfiguration {
    const round = this.type === 'doughnut';
    return {
      type: this.type,
      data: {
        labels: this.labels,
        datasets: this.datasets.map((d, i) => {
          const color = d.color ?? PALETTE[i % PALETTE.length];
          return {
            label: d.label, data: d.data,
            borderColor: round ? '#fff' : color,
            backgroundColor: round ? this.datasets.length === 1 ? PALETTE : color : this.type === 'line' ? `${color}22` : color,
            fill: this.type === 'line', tension: 0.35, pointRadius: 2, borderRadius: this.type === 'bar' ? 6 : 0
          };
        })
      } as any,
      options: {
        responsive: true, maintainAspectRatio: false, animation: { duration: 300 },
        plugins: {
          legend: { display: round || this.datasets.length > 1, position: 'bottom' },
          tooltip: this.percent ? { callbacks: { label: (c: any) => `${c.dataset.label}: ${Math.round(c.parsed.y * 100)}%` } } : {}
        },
        scales: round ? {} : {
          x: { stacked: this.stacked, grid: { display: false } },
          y: {
            stacked: this.stacked, beginAtZero: true, max: this.percent ? 1 : undefined,
            ticks: this.percent ? { callback: (v: any) => `${Math.round(v * 100)}%` } : {}
          }
        }
      } as any
    };
  }

  protected firstUpdated() { this.chart = new Chart(this.canvas, this.config()); }

  protected updated(changed: PropertyValues) {
    if (!this.chart || !changed.size || (changed.size === 1 && changed.has('heading'))) return;
    if (changed.has('type')) {
      this.chart.destroy();
      this.chart = new Chart(this.canvas, this.config());
      return;
    }
    const next = this.config();
    this.chart.data = next.data;
    this.chart.options = next.options as any;
    this.chart.update();
  }

  disconnectedCallback() {
    super.disconnectedCallback();
    this.chart?.destroy();
    this.chart = undefined;
  }

  connectedCallback() {
    super.connectedCallback();
    // Re-attached after a move in the DOM: rebuild the chart on the existing canvas.
    if (this.hasUpdated && !this.chart) this.chart = new Chart(this.canvas, this.config());
  }

  render() {
    return html`<div class="card" part="card">
      ${this.heading ? html`<h3>${this.heading}</h3>` : ''}
      ${this.subtitle ? html`<div class="muted">${this.subtitle}</div>` : ''}
      <div class="wrap"><canvas role="img" aria-label=${this.heading || 'chart'}></canvas></div>
    </div>`;
  }
}

declare global { interface HTMLElementTagNameMap { 'hl-chart-widget': HlChartWidget; } }
