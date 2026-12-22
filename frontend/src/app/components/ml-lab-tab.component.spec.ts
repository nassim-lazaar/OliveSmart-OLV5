import { ComponentFixture, TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { MlLabTabComponent } from './ml-lab-tab.component';
import { AuthService } from '../core/auth.service';
import { OliveApiService } from '../core/api.service';
import { ExperimentsReport } from '../core/models';

const sampleReport: ExperimentsReport = {
  generated_at: '2026-12-01T00:00:00Z',
  dataset_version: 'morocco_v2_synth',
  dataset_rows: 1200,
  best_model: 'xgboost',
  model_version: 'olv5-2026.1',
  deployment_approved: true,
  deployment_gate_failures: [],
  conformal_cqr_margin_kg_ha: 420,
  target_confidence: 0.9,
  synthetic_disaggregation: true,
  model_comparison: {
    custom_lgbm: { mae_kg_ha: 410, r2: 0.72 },
    xgboost: { mae_kg_ha: 380, r2: 0.79, interval_coverage: 0.91 },
    ridge: { mae_kg_ha: 520, r2: 0.55 },
  },
  inter_region_test: {
    held_out_region: 'Oriental',
    mae_kg_ha: 495,
    r2: 0.61,
    interval_coverage: 0.884,
  },
  horizon_comparison: {
    horizon_6m: { mae_kg_ha: 450, r2: 0.66 },
    horizon_1m: { mae_kg_ha: 340, r2: 0.82 },
  },
  ablation_study: {
    climate_only: { mae_kg_ha: 600, r2: 0.45 },
    full_features: { mae_kg_ha: 380, r2: 0.79 },
  },
  history_dependency: {},
  bias_analysis: {
    by_region: {
      Oriental: { mae_kg_ha: 495, bias_pct: -12.4 },
      'Fes-Meknes': { mae_kg_ha: 320, bias_pct: 3.1 },
    },
    by_variety: {},
    by_irrigation_mode: {},
  },
  global_shap_importance: {},
};

describe('MlLabTabComponent', () => {
  let fixture: ComponentFixture<MlLabTabComponent>;
  let component: MlLabTabComponent;
  let apiMock: { triggerTraining: jest.Mock; extractErrorMessage: jest.Mock };
  const canTrainModel = signal(true);

  beforeEach(async () => {
    apiMock = {
      triggerTraining: jest.fn(),
      extractErrorMessage: jest.fn(() => 'Train failed'),
    };

    await TestBed.configureTestingModule({
      imports: [MlLabTabComponent],
      providers: [
        { provide: AuthService, useValue: { canTrainModel: canTrainModel.asReadonly() } },
        { provide: OliveApiService, useValue: apiMock },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(MlLabTabComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('report', sampleReport);
    fixture.detectChanges();
  });

  it('orders preferred model rows first and appends extra dynamic models', () => {
    const names = component.modelRows().map((r) => r.name);
    expect(names).toEqual([
      'baseline_mean',
      'ridge',
      'random_forest',
      'xgboost',
      'catboost',
      'resmlp_pytorch',
      'custom_lgbm',
    ]);
  });

  it('highlights the champion model row in the comparison table', () => {
    const highlightedRows = fixture.nativeElement.querySelectorAll('tr.row-highlight');
    expect(highlightedRows.length).toBe(1);
    expect(highlightedRows[0].textContent).toContain('xgboost');
    expect(highlightedRows[0].textContent).toContain('★');
  });

  it('shows the synthetic disaggregation methodological disclaimer banner', () => {
    expect(component.isSyntheticDisaggregation()).toBe(true);
    const banner = fixture.nativeElement.querySelector('.banner-warn');
    const label = fixture.nativeElement.querySelector('.method-note-label');
    expect(label?.textContent).toContain('Note méthodologique (intégrité des données)');
    expect(banner?.textContent).toContain('Track A');
    expect(banner?.textContent).toContain('Track B');
  });

  it('computes inter-region coverage percentage, ablation best stage, and bias groups', () => {
    expect(component.hasInterRegion()).toBe(true);
    expect(component.interRegionCoveragePct()).toBe('88.4');
    expect(component.ablationEntries().find((e) => e.key === 'full_features')?.isBest).toBe(true);
    expect(component.biasGroups().length).toBe(3);
    expect(component.abs(-12.4)).toBe(12.4);
  });

  it('handles triggerRetrain success and failure states', async () => {
    apiMock.triggerTraining.mockResolvedValue({ status: 'STARTED' });
    await component.triggerRetrain();
    expect(component.trainMsg()).toEqual(
      expect.objectContaining({ kind: 'ok' })
    );

    apiMock.triggerTraining.mockRejectedValue(new Error('offline'));
    await component.triggerRetrain();
    expect(component.trainMsg()).toEqual({ kind: 'err', text: 'Train failed' });
  });
});
