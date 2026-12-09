import { useState } from 'react';
import { api } from '../api';
import { useWork } from '../context/work';
import { useSaveAction } from '../hooks/useSaveAction';
import { Modal } from './Modal';
import { Button } from './ui/button';

const fields = [
  { name: 'address', label: '새주소', maxLength: 500, required: true },
  { name: 'consumerNumber', label: '수용가번호', maxLength: 100 },
  { name: 'name', label: '성명', maxLength: 100 },
  { name: 'meterNumber', label: '계량기번호', maxLength: 100 },
  { name: 'managementNumber', label: '관리번호', maxLength: 100 },
  { name: 'industry', label: '업종', maxLength: 100 },
] as const;

export function WorksiteRegistration({ onClose }: { onClose: () => void }) {
  const { blocks, openSite } = useWork();
  const [middle, setMiddle] = useState('');
  const { busy, error, save } = useSaveAction();
  return (
    <Modal title="수용가 신규 등록" onClose={onClose} busy={busy}>
      <form
        onSubmit={async (event) => {
          event.preventDefault();
          const form = new FormData(event.currentTarget);
          const value = (key: string) => String(form.get(key) ?? '').trim();
          let id: number | undefined;
          const saved = await save(async () => {
            id = (
              await api.createSite({
                address: value('address'),
                consumerNumber: value('consumerNumber'),
                name: value('name'),
                meterNumber: value('meterNumber'),
                managementNumber: value('managementNumber'),
                industry: value('industry'),
                middleBlock: value('middleBlock'),
                smallBlock: value('smallBlock'),
              })
            ).id;
          }, '수용가를 등록했습니다.');
          if (saved && id !== undefined) {
            onClose();
            openSite(id);
          }
        }}
      >
        {fields.map((field) => (
          <label className="field" key={field.name}>
            {field.label}
            <input
              name={field.name}
              required={'required' in field}
              maxLength={field.maxLength}
              disabled={busy}
            />
          </label>
        ))}
        <label className="field">
          중블록
          <select
            name="middleBlock"
            value={middle}
            onChange={(e) => setMiddle(e.target.value)}
            disabled={busy}
          >
            <option value="">미지정</option>
            {blocks
              .filter((block) => !block.parentId)
              .map((block) => (
                <option key={block.id} value={block.id}>
                  {block.name}
                </option>
              ))}
          </select>
        </label>
        <label className="field">
          소블록
          <select key={middle} name="smallBlock" disabled={busy || !middle}>
            <option value="">미지정</option>
            {blocks
              .filter((block) => block.parentId === middle)
              .map((block) => (
                <option key={block.id} value={block.id}>
                  {block.name}
                </option>
              ))}
          </select>
        </label>
        {error && (
          <p className="form-error" role="alert">
            {error}
          </p>
        )}
        <Button type="submit" className="primary-btn full" disabled={busy}>
          {busy ? '등록 중…' : '등록'}
        </Button>
      </form>
    </Modal>
  );
}
