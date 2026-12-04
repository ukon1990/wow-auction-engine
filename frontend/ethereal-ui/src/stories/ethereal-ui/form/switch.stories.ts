import type { Meta, StoryObj } from '@storybook/angular';

import { SwitchComponent } from '../../../public-api';

const meta: Meta<SwitchComponent> = {
  title: 'Ethereal UI/Form',
  component: SwitchComponent,
  tags: ['autodocs'],
  parameters: {
    layout: 'centered',
    docs: {
      description: {
        component:
          'On/off switch (`role="switch"`) for settings that apply at once. Renders its own label and description, or points at text elsewhere with `labelledBy`/`describedBy`. A disabled switch reads as off and shows its reason.',
      },
    },
  },
  argTypes: {
    checked: { control: 'boolean' },
    disabled: { control: 'boolean' },
    checkedChange: { action: 'checkedChange' },
  },
};

export default meta;

export const Switch: StoryObj<SwitchComponent> = {
  args: {
    label: 'Upload after each session',
    description: 'Sends what the addon saved when you log out or /reload.',
    checked: true,
    disabled: false,
    disabledReason: '',
  },
};

export const SwitchDisabled: StoryObj<SwitchComponent> = {
  args: {
    label: 'Upload after each session',
    description: 'Sends what the addon saved when you log out or /reload.',
    checked: true,
    disabled: true,
    disabledReason: 'Sign in to upload after each session.',
  },
};
